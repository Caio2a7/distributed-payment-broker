# Distributed Payment Broker

A study project for the Distributed Programming course (DIM0502) at UFRN, built around the two pattern catalogs used in class:

- ***Remoting Patterns*** (Völter, Kircher and Zdun) shape the custom middleware: broker, requestor, invoker, marshaller, lifecycle management and the asynchronous invocation styles.
- ***Patterns of Distributed Systems*** (Unmesh Joshi) shape how the nodes talk and stay consistent: Single-Socket Channel for the TCP connections, HeartBeat and Lease for the Lookup registrations, Idempotent Receiver so a retried payment is never charged twice, and a Write-Ahead Log that makes the ledger durable.

A card-acquiring platform built in two layers:

1. **A remote-object middleware written from scratch** (no Spring, no RPC framework) that implements the *Remoting Patterns* catalog over its own binary TCP protocol and HTTP/JSON. The legacy core (payment authorizer and merchant ledger) runs on it.
2. **A Spring Cloud microservice layer** around that legacy core, with an API Gateway, JWT authentication with roles, service discovery, centralized configuration, secrets management, resilience patterns, an AI risk-analysis and merchant-assistant service (Spring AI with RAG, chat memory and MCP), a serverless validation function, observability and chaos engineering, all deployed to AWS with Terraform.

![Architecture](docs/architecture.png)

## How a payment flows

1. A merchant logs in and calls `POST /payments` on the **API Gateway** (Spring Cloud Gateway) with its JWT and an `Idempotency-Key`. The gateway rejects missing, forged or expired tokens, applies a Redis-backed rate limit per account and load-balances (`lb://`) across the orchestrator instances found in **Eureka**.
2. The **Orchestrator** checks the token again, takes the merchant id from it (never from the body) and validates the card on **AWS Lambda** (Luhn, expiry, brand), through an HTTP Interface client with retry and circuit breaker, signing the call with SigV4.
3. It asks **dpb-ai** for a risk assessment over **GraphQL**. Small amounts are decided by rules; larger ones go to an LLM on **Amazon Bedrock**, grounded with **RAG** (pgvector) and the merchant's history fetched through the **MCP server**. If the AI is slow or down, the orchestrator falls back to local rules.
4. Approved payments go to the **legacy authorizer** on the custom middleware. The orchestrator asks the middleware **Lookup** where the `payments` object lives and calls that node directly (Direct Broker). The authorizer computes the merchant discount rate, records the transaction and credits the **ledger**, which writes it to its log before answering.

The same gateway also exposes `POST /assistant/chat`: a merchant assistant with per-merchant memory that answers questions about balance, statement, fees and policies.

## Accounts and security

| Role | Who | Can |
|---|---|---|
| `MERCHANT` | A store, after approval | Pay and refund as itself, chat with the assistant, read its own balance and statement (`/merchants/me`) |
| `SUPPORT` | Staff, created by an admin | List merchant applications and merchants (`GET /admin/merchants`) |
| `ADMIN` | Staff, the first one bootstrapped from Vault | Everything `SUPPORT` can, plus approve or reject applications and create staff |

Onboarding: a store signs up with `POST /auth/register` (e-mail, password, trading name, CNPJ) and gets a `PENDING` account that cannot log in. An admin approves it with `POST /admin/merchants/{id}/approve`; the ledger then creates the merchant and generates its 15-digit merchant id (MID), which goes into every token the store gets from `POST /auth/login`.

- **Tokens:** the orchestrator issues HS256 JWTs (1 h) with the account id, role and MID. The signing key lives in Vault and is shared only with the gateway. The gateway authenticates at the edge; the orchestrator authorizes each route by role.
- **Passwords:** hashed with BCrypt by the orchestrator. The ledger stores only the hash, and a login for an unknown e-mail costs the same BCrypt time as a wrong password.
- **Idempotency:** `POST /payments` requires an `Idempotency-Key` header. A retry with the same key returns the original answer without charging again; the same key with a different payment is rejected. If the ledger does not answer, the payment returns `503 FAILED` and retrying with the same key is safe.
- **Serverless:** the Lambda function URL requires AWS IAM, and only the apps instance role may call it.

## Highlights

### Custom middleware (`dpb-middleware`)

Plain Java 21 with virtual threads, built following *Remoting Patterns* (Völter, Kircher and Zdun):

- **Direct Broker:** no central broker process. Each node serves its remote objects on its own ports, and clients resolve locations through the **Lookup** (hosted by the ledger), with leases, heartbeats and round robin across instances.
- **Server side:** `Invoker` dispatching by reflection on `@RemoteObject` / `@MethodMapping`, and lifecycle strategies `@Static`, `@PerRequest`, `@Pooled` and `@ClientDependent` (with lease and passivation).
- **Client side:** `Requestor` building client proxies from interfaces, with synchronous calls and the four asynchronous styles: fire and forget (`@OneWay`), sync with server (`@SyncWithServer`), poll object (`PollObject`) and result callback (`ResultCallback`).
- **Protocol plug-ins:** a TCP plug-in with a length-prefixed binary format ([wire format](docs/wire-protocol.md)) and an HTTP/JSON plug-in, behind the same `ServerRequestHandler`.
- **Extensibility:** invocation interceptors and an invocation context carried in headers (`@Header`).
- **Fluent bootstrap:** `DpbApplication.create(...).register(...).plugin(...).run()`, with configuration loaded from the Config Server and secrets from Vault.

### Legacy core

- **Ledger durability:** every change (credit, refund, account created, merchant approved or rejected) is appended to a **Write-Ahead Log** with `fsync` before memory changes, and replayed on startup. A torn last line from a crash is discarded. One lock serializes check, write and apply, so a refund can never race a balance check. Plain Java, no database.
- **Idempotent Receiver** in two places: the authorizer returns the stored answer for a repeated key, and the ledger refuses a fingerprint it already applied, which also covers retries that land on the other authorizer.

### Microservices

| Concern | Implementation |
|---|---|
| Edge | Spring Cloud Gateway: JWT validation (Spring Security, WebFlux), `Retry` filter (connection refused only, so payments are never duplicated) and `RequestRateLimiter` (Redis token bucket per account, per IP before login). Actuator only on the private management port 8001 |
| Security | Spring Security OAuth2 resource server on gateway and orchestrator, roles `MERCHANT`, `SUPPORT`, `ADMIN`, BCrypt, JWT key in Vault |
| Discovery | Eureka in a two-node peer-aware cluster |
| Configuration | Spring Cloud Config Server backed by Git (`dpb-config-repo/`), fail-fast clients, runtime refresh via `/actuator/refresh` |
| Secrets | HashiCorp Vault (KV v2), read by the Spring services and the custom middleware |
| Resilience | Resilience4j: circuit breaker, retry with exponential backoff, bulkhead, rate limiter and timeouts, with fallbacks |
| Inter-service calls | Declarative HTTP Interface clients (`@GetExchange` / `@PostExchange`) and a GraphQL client |
| AI | Spring AI on Bedrock (Nova 2 Lite and Titan Embeddings v2), RAG over pgvector, JDBC chat memory, a custom MCP server plus a third-party MCP server (`mcp-server-fetch`), with a guard that pins the merchant id and allow-lists hosts |
| Serverless | Spring Cloud Function on AWS Lambda (Java 21) behind an IAM-authenticated function URL |
| Observability | Micrometer, Prometheus and a Grafana dashboard (golden signals and circuit breaker states), distributed tracing with Zipkin |
| Chaos | Chaos Monkey for Spring Boot, scripted to open every circuit breaker under load and recover |

The services follow the [twelve-factor methodology](docs/twelve-factor.md).

## Modules

| Module | Port(s) | Role |
|---|---|---|
| `dpb-middleware` | | Custom remote-object middleware (library) |
| `dpb-authorizer` | 8081 HTTP, 9081 TCP | Legacy: card validation, fees, idempotent authorization |
| `dpb-ledger` | 8082 HTTP, 9082 TCP | Legacy: balances, statements and accounts in a Write-Ahead Log, hosts the Lookup |
| `dpb-api-gateway` | 8000, 8001 (actuator) | Single entry point, JWT at the edge |
| `dpb-eureka-server` | 8761, 8762 | Service discovery cluster |
| `dpb-config-server` | 8888 | Centralized configuration |
| `dpb-orchestrator` | 8100, 8101 | Payments, accounts, token issuing and resilience |
| `dpb-ai` | 8300, 8301 | Risk analysis (GraphQL) and merchant assistant |
| `dpb-mcp-server` | 8500 | MCP tools `saldo`, `extrato`, `cotar_taxa` over the legacy system |
| `dpb-validation-function` | 8400 locally | Card validation, deployed as an AWS Lambda |

## Running locally

Requirements: Java 21, Maven, Docker, [uv](https://docs.astral.sh/uv/) (`uvx` runs the third-party MCP server) and AWS credentials with Amazon Bedrock access.

```bash
make        # build and run the tests, add server1/server2 to /etc/hosts
make run    # start everything in dependency order, then run the end-to-end checks
make stop   # stop everything make run started
```

`make run` generates the local secrets in `.run/dev.env` on first use, brings up Vault, Postgres/pgvector, Redis, Zipkin, Prometheus (`:9091`) and Grafana (`:3000`) with Docker Compose, then the services, each one only after the services it calls are up. It ends by logging in as the admin, approving a demo merchant (`loja@dpb.local`), paying, repeating the payment with the same key and checking that the merchant is kept out of the admin routes. Logs and the ledger's log file go to `.run/`.

```bash
set -a; . .run/dev.env; set +a
TOKEN=$(curl -s localhost:8000/auth/login -H 'Content-Type: application/json' \
  -d "{\"email\":\"loja@dpb.local\",\"password\":\"$DPB_MERCHANT_PASSWORD\"}" | jq -r .accessToken)

curl -X POST localhost:8000/payments -H "Authorization: Bearer $TOKEN" -H 'Idempotency-Key: order-0001' \
  -H 'Content-Type: application/json' \
  -d '{"operation":"PAYMENT","cardNumber":"5555555555554444","expMonth":12,"expYear":2030,"amount":3300,"installments":1}'

curl -X POST localhost:8000/assistant/chat -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"message":"Qual o meu saldo?"}'

curl localhost:8000/merchants/me -H "Authorization: Bearer $TOKEN"
```

An Insomnia collection with login, onboarding, admin, payments, chat and internal requests is in `scripts/demo/dpb-localhost.insomnia.json`; fill `admin_password` and `merchant_password` in its environment from `.run/dev.env`.

## Deploying to AWS

`cloud/deploy.sh` builds the jars, provisions the infrastructure with Terraform (`cloud/main.tf`), seeds Vault and installs every service as a systemd unit. Secrets are generated once into `cloud/secrets.env` (git-ignored), which also holds the admin and demo merchant passwords.

| EC2 instance | Runs |
|---|---|
| `api-gateway` | API Gateway and Redis |
| `infra` | Eureka (2 nodes), Config Server, Vault, Prometheus, Grafana, Zipkin |
| `apps` | 2 orchestrators, 2 dpb-ai, MCP server |
| `postgres` | Postgres with pgvector |
| `ledger` | Ledger and Lookup (fixed private IP), log file on disk |
| `authorizer` (x2) | Legacy authorizers, self-registered in the Lookup |

Card validation runs on Lambda and the LLM on Bedrock, both reached through the apps instance IAM role. Only the gateway port 8000 is public; everything else is restricted to the VPC and the admin IP. `terraform destroy` in `cloud/` removes it all. Demo scripts for the deployment (tunnel, rate limit, config refresh, Vault, chaos, capacity) are described in [scripts/demo/README.md](scripts/demo/README.md).

## Capacity test

Measured on AWS with JMeter (`scripts/demo/knee.sh`), ramping 2 more users every 20 s, before authentication was added:

| Users | Throughput | Avg latency | p95 | Errors |
|---|---|---|---|---|
| 8 | 43.9 req/s | 181 ms | 241 ms | 0% |
| 10 | 60.1 req/s | 165 ms | 215 ms | 0% |
| 12 | 81.7 req/s | 143 ms | 170 ms | 0% |
| 14 | 88.0 req/s | 157 ms | 242 ms | 0.08% |
| 16 | 124.0 req/s | | | 33% (503) |

- **Knee capacity:** 12 users, about 82 req/s (highest throughput/latency ratio).
- **Usable capacity:** about 88 req/s (14 users), the highest throughput with errors under 0.1%.
- **Bottleneck:** the account's Lambda concurrency limit (10). Beyond it the Lambda returns 429, the `validation` circuit breaker opens and the orchestrator fails fast with 503, which is why throughput seems to grow at 16 users.

## Known limitations

- **Vault runs in dev mode** with one root token shared by every service. Its storage is in memory, so restarting the `infra` instance loses the secrets until `cloud/deploy.sh` seeds them again. A production setup would use persistent storage, unsealing and one policy per service.
- **The Lookup accepts registrations from anyone who reaches its TCP port.** Ports are closed to everything but the VPC and the admin IP, but a machine inside the VPC could register as `payments`.
- **Traffic inside the VPC is plain HTTP and TCP**, card numbers included. The edge is plain HTTP too (no TLS termination).
- **The ledger's log has no snapshot**: startup replays the whole file, fine up to a few million events.
- **The authorizer's idempotency cache is in memory.** After a restart, a repeated key falls through to the ledger, which still refuses to apply it twice and reports it as completed.

## Repository layout

```
dpb-middleware/               custom middleware library
dpb-authorizer/ dpb-ledger/   legacy services on the middleware
dpb-*/                        Spring Cloud services
dpb-config-repo/              Config Server properties (local and aws profiles)
observability/                Prometheus and Grafana provisioning
cloud/                        Terraform and deploy script
scripts/                      local runner, login helpers, Vault seeding, AWS demo scripts and JMeter plans
docs/                         architecture diagram, twelve-factor notes, wire format
```

Every push runs `mvn verify` on GitHub Actions. Licensed under MIT.

## Context

Domain identifiers and some messages are in Portuguese.
