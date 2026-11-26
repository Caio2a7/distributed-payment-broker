# Distributed Payment Broker

![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F?logo=springboot&logoColor=white)
![Spring Cloud](https://img.shields.io/badge/Spring%20Cloud-2025.1-6DB33F?logo=spring&logoColor=white)
![Spring AI](https://img.shields.io/badge/Spring%20AI-2.0-6DB33F?logo=spring&logoColor=white)
![AWS](https://img.shields.io/badge/AWS-EC2%20%7C%20Lambda%20%7C%20Bedrock-FF9900?logo=amazonwebservices&logoColor=white)
![Terraform](https://img.shields.io/badge/Terraform-IaC-844FBA?logo=terraform&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker&logoColor=white)
![GraphQL](https://img.shields.io/badge/GraphQL-E10098?logo=graphql&logoColor=white)

A card-acquiring platform built in two layers:

1. **A remote-object middleware written from scratch** (no Spring, no RPC framework) that implements the *Remoting Patterns* catalog over its own binary TCP protocol and HTTP/JSON. The legacy core (payment authorizer and merchant ledger) runs on it.
2. **A Spring Cloud microservice layer** around that legacy core, with an API Gateway, service discovery, centralized configuration, secrets management, resilience patterns, an AI risk-analysis and merchant-assistant service (Spring AI with RAG, chat memory and MCP), a serverless validation function, observability and chaos engineering, all deployed to AWS with Terraform.

![Architecture](docs/architecture.png)

## How a payment flows

1. The client calls `POST /payments` on the **API Gateway** (Spring Cloud Gateway). It applies a Redis-backed rate limit per IP and load-balances (`lb://`) across the orchestrator instances found in **Eureka**.
2. The **Orchestrator** validates the card on **AWS Lambda** (Luhn, expiry, brand), through an HTTP Interface client with retry and circuit breaker.
3. It asks **dpb-ai** for a risk assessment over **GraphQL**. Small amounts are decided by rules; larger ones go to an LLM on **Amazon Bedrock**, grounded with **RAG** (pgvector) and the merchant's history fetched through the **MCP server**. If the AI is slow or down, the orchestrator falls back to local rules.
4. Approved payments go to the **legacy authorizer** on the custom middleware. The orchestrator asks the middleware **Lookup** where the `payments` object lives and calls that node directly (Direct Broker). The authorizer computes the merchant discount rate, records the transaction and credits the **ledger**.

The same gateway also exposes `POST /assistant/chat`: a merchant assistant with per-merchant memory that answers questions about balance, statement, fees and policies.

## Highlights

### Custom middleware (`dpb-middleware`)

Plain Java 21 with virtual threads, built following *Remoting Patterns* (Völter, Kircher and Zdun):

- **Direct Broker:** no central broker process. Each node serves its remote objects on its own ports, and clients resolve locations through the **Lookup** (hosted by the ledger), with leases, heartbeats and round robin across instances.
- **Server side:** `Invoker` dispatching by reflection on `@RemoteObject` / `@MethodMapping`, and lifecycle strategies `@Static`, `@PerRequest`, `@Pooled` and `@ClientDependent` (with lease and passivation).
- **Client side:** `Requestor` building client proxies from interfaces, with synchronous calls and the four asynchronous styles: fire and forget (`@OneWay`), sync with server (`@SyncWithServer`), poll object (`PollObject`) and result callback (`ResultCallback`).
- **Protocol plug-ins:** a TCP plug-in with a length-prefixed binary format ([wire format](docs/wire-protocol.md)) and an HTTP/JSON plug-in, behind the same `ServerRequestHandler`.
- **Extensibility:** invocation interceptors and an invocation context carried in headers (`@Header`).
- **Fluent bootstrap:** `DpbApplication.create(...).register(...).plugin(...).run()`, with configuration loaded from the Config Server and secrets from Vault.

### Microservices

| Concern | Implementation |
|---|---|
| Edge | Spring Cloud Gateway: `Retry` filter (connection refused only, so payments are never duplicated) and `RequestRateLimiter` (Redis token bucket, keyed by client IP) |
| Discovery | Eureka in a two-node peer-aware cluster |
| Configuration | Spring Cloud Config Server backed by Git (`dpb-config-repo/`), fail-fast clients, runtime refresh via `/actuator/refresh` |
| Secrets | HashiCorp Vault (KV v2), read by both Spring services and the custom middleware |
| Resilience | Resilience4j: circuit breaker, retry with exponential backoff, bulkhead, rate limiter and timeouts, with fallbacks |
| Inter-service calls | Declarative HTTP Interface clients (`@GetExchange` / `@PostExchange`) and a GraphQL client |
| AI | Spring AI on Bedrock (Nova 2 Lite and Titan Embeddings v2), RAG over pgvector, JDBC chat memory, a custom MCP server plus a third-party MCP server (`mcp-server-fetch`), with a guard that pins the merchant id and allow-lists hosts |
| Serverless | Spring Cloud Function on AWS Lambda (Java 21) behind a function URL |
| Observability | Micrometer, Prometheus and a Grafana dashboard (golden signals and circuit breaker states), distributed tracing with Zipkin |
| Chaos | Chaos Monkey for Spring Boot, scripted to open every circuit breaker under load and recover |

The services follow the [twelve-factor methodology](docs/twelve-factor.md).

## Modules

| Module | Port(s) | Role |
|---|---|---|
| `dpb-middleware` | | Custom remote-object middleware (library) |
| `dpb-authorizer` | 8081 HTTP, 9081 TCP | Legacy: card validation, fees, idempotent authorization |
| `dpb-ledger` | 8082 HTTP, 9082 TCP | Legacy: merchant balances and statements, hosts the Lookup |
| `dpb-api-gateway` | 8000 | Single entry point |
| `dpb-eureka-server` | 8761, 8762 | Service discovery cluster |
| `dpb-config-server` | 8888 | Centralized configuration |
| `dpb-orchestrator` | 8100, 8101 | Payment orchestration and resilience |
| `dpb-ai` | 8300, 8301 | Risk analysis (GraphQL) and merchant assistant |
| `dpb-mcp-server` | 8500 | MCP tools `saldo`, `extrato`, `cotar_taxa` over the legacy system |
| `dpb-validation-function` | 8400 locally | Card validation, deployed as an AWS Lambda |

## Running locally

Requirements: Java 21, Maven, Docker, [uv](https://docs.astral.sh/uv/) (`uvx` runs the third-party MCP server) and AWS credentials with Amazon Bedrock access.

```bash
make        # build and test, create local secrets in .run/dev.env, add server1/server2 to /etc/hosts
make run    # start the infrastructure and every service in dependency order, then run an end-to-end payment
make stop   # stop everything make run started
```

`make run` brings up Vault, Postgres/pgvector, Redis, Zipkin, Prometheus (`:9091`) and Grafana (`:3000`) with Docker Compose, then the services, each one only after the services it calls are up. Logs go to `.run/`.

```bash
curl -X POST localhost:8000/payments -H 'Content-Type: application/json' \
  -d '{"mid":"100202604812345","operation":"PAYMENT","cardNumber":"5555555555554444","expMonth":12,"expYear":2030,"amount":3300,"installments":1}'

curl -X POST localhost:8000/assistant/chat -H 'X-Merchant-Id: 100202607965432' -H 'Content-Type: application/json' \
  -d '{"message":"Qual o meu saldo?"}'

curl localhost:8082/_lookup    # where every remote object lives
```

An Insomnia collection with payments, chat and internal requests is in `scripts/demo/dpb-localhost.insomnia.json`.

## Deploying to AWS

`cloud/deploy.sh` builds the jars, provisions the infrastructure with Terraform (`cloud/main.tf`) and installs every service as a systemd unit:

| EC2 instance | Runs |
|---|---|
| `api-gateway` | API Gateway and Redis |
| `infra` | Eureka (2 nodes), Config Server, Vault, Prometheus, Grafana, Zipkin |
| `apps` | 2 orchestrators, 2 dpb-ai, MCP server |
| `postgres` | Postgres with pgvector |
| `ledger` | Ledger and Lookup (fixed private IP) |
| `authorizer` (x2) | Legacy authorizers, self-registered in the Lookup |

Card validation runs on Lambda and the LLM on Bedrock, accessed through an instance IAM role. Only the gateway is public; everything else is restricted to the VPC and the admin IP. `terraform destroy` in `cloud/` removes it all. Demo scripts for the deployment (tunnel, rate limit, config refresh, Vault, chaos, capacity) are described in [scripts/demo/README.md](scripts/demo/README.md).

## Capacity test

Measured on AWS with JMeter (`scripts/demo/knee.sh`), ramping 2 more users every 20 s:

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

## Repository layout

```
dpb-middleware/            custom middleware library
dpb-authorizer/ dpb-ledger/   legacy services on the middleware
dpb-*/                     Spring Cloud services
dpb-config-repo/           Config Server properties (local and aws profiles)
observability/             Prometheus and Grafana provisioning
cloud/                     Terraform and deploy script
scripts/                   local runner, Vault seeding, AWS demo scripts and JMeter plans
docs/                      architecture diagram, twelve-factor notes, wire format
```

## Context

Built for the Distributed Programming course (DIM0502) at UFRN. Domain identifiers and some messages are in Portuguese.
