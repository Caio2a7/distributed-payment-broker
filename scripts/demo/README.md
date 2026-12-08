# AWS demo scripts

These scripts drive the AWS deployment created by `cloud/deploy.sh`. They read the IPs from `terraform output` (in `cloud/`), the passwords from `cloud/secrets.env` and connect over SSH with `cloud/dpb-key.pem`, so they work again after any new `terraform apply`. Scripts that send payments log in as the demo merchant `loja@dpb.local` first, creating and approving it with the admin account if it does not exist yet (`scripts/auth.sh`).

| Script | What it shows |
|---|---|
| `tunnel.sh start` | Opens a background SSH tunnel to the `apps` EC2 (`localhost` 8100, 8101, 8300, 8301, 8500) and waits for it. `tunnel.sh stop` closes it. GraphQL, MCP and the actuators have no public port. |
| `02-preparar.sh` | Clears the chat memory, disables Chaos Monkey and prints service health and circuit breaker states. |
| `03-rate-limit.sh` | 60 concurrent payments from one merchant: its bucket's burst (20) goes through and the rest gets `429` from the gateway. |
| `04-fail-fast.sh` | An orchestrator pointed at a missing Config Server refuses to start. |
| `05-refresh.sh 4000` | Changes `dpb.max-amount`, pushes it to the config repo and calls `/actuator/refresh` on both orchestrators. A payment above R$ 40.00 now returns `422`. Restore with `05-refresh.sh 5000000`. |
| `06-vault.sh` | Lists the keys of `secret/dpb-ai` (not the values) and shows `dpb-ai` connected to Postgres with the password read from Vault. |
| `07-jmeter.sh` | JMeter GUI with `jmeter/carga.jmx`: 8 users (below the knee), 8 req/s, 15 min, with the merchant token and a new `Idempotency-Key` per request. |
| `chaos.sh start` | Starts headless JMeter load and waits 30 s at 0% errors. Then enables Chaos Monkey exceptions on both `dpb-ai`, stops both legacy authorizers and removes the Lambda concurrency. Ends with all 6 circuit breakers OPEN. |
| `chaos.sh stop` | Reverts everything, waits for the 6 circuit breakers to go HALF_OPEN and then CLOSED, and stops the load 15 s later. |
| `knee.sh` | JMeter GUI with `jmeter/knee.jmx`: ramps from 2 to 18 users, 2 more every 20 s. A tearDown groups samples by active users and prints the knee and usable capacity. Raises the gateway rate limit during the run and restores it when JMeter closes. |

The JMeter scripts forward extra arguments to `jmeter` (e.g. `07-jmeter.sh -JTHREADS=10`; `-n` runs headless).

## Resilience demo

1. `02-preparar.sh`, then open Grafana (`http://<infra>:3000`, dashboard "DPB - Unidade 3", last 10 min).
2. `chaos.sh start`: for 30 s Grafana shows 0% errors and all circuit breakers CLOSED. Then the 5xx rate rises, fallbacks and fast-fails appear and the circuit breakers turn OPEN.
3. `chaos.sh stop`: errors drop back to 0 and the circuit breakers return to CLOSED.

## Endpoints

| Service | URL |
|---|---|
| API Gateway (public) | `http://<gateway>:8000`: `/auth/register`, `/auth/login`, then `/payments`, `/assistant/chat`, `/merchants/me` and `/admin/merchants` with `Authorization: Bearer <token>` |
| API Gateway actuator | `http://<gateway>:8001/actuator/health` (VPC and admin IP only) |
| Eureka | `http://<infra>:8761` and `:8762` |
| Config Server | `http://<infra>:8888/dpb-orchestrator/aws` |
| Grafana / Prometheus / Zipkin | `http://<infra>:3000`, `:9091`, `:9411` |
| Actuator, Chaos Monkey, GraphQL, MCP | `http://localhost:8100`, `:8101`, `:8300/graphql`, `:8500/mcp` (through the tunnel) |

Except for the gateway port 8000, ports are only open to the VPC and the admin IP (`admin_cidr` in Terraform). The Lambda URL requires AWS IAM, so only the orchestrators can call it.

The Insomnia collection `dpb-localhost.insomnia.json` has the same requests for the local stack (`make run`): account (admin and merchant login, sign-up, `/merchants/me`), admin (pending applications, approve, reject, create `SUPPORT`), payments (approved and idempotent, held for review by the AI, rejected by the Lambda), chat (memory, RAG, own MCP, third-party MCP) and internals (GraphQL, Eureka, MCP `tools/list`). Logins are chained into the other requests; fill `admin_password` and `merchant_password` from `.run/dev.env`.
