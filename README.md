# Distributed Payment Broker (DPB)

Sistema distribuído de intermediação de pagamentos sobre um middleware próprio de objetos remotos (Remoting Patterns), no padrão Direct Broker: cada nó atende HTTP/JSON e TCP binário nas próprias portas e chama os outros direto. O Lookup (onde cada objeto está, com leases e round robin) roda dentro do ledger.

## Requisitos

- Java 21+
- Maven 3.8+
- GNU Make (opcional, atalhos de build e execução)
- Apache JMeter 5.6+
- AWS CLI (para controle de instâncias remotas)

## Configuração de Ambiente (.env)

Copie o arquivo de exemplo e preencha as variáveis de ambiente antes da execução:

```bash
cp .env.example .env
```

Defina no `.env` os parâmetros de rede e as credenciais necessárias:
- `AWS_ACCESS_KEY_ID` e `AWS_SECRET_ACCESS_KEY`: Chaves de acesso AWS para gerenciar instâncias
- `AWS_REGION`: Região da AWS (padrão: `us-east-1`)

## Compilação

Execute a compilação a partir da raiz do repositório:

```bash
make
```

Equivale a `make build` ou `mvn clean package` (roda também os testes do middleware).

Módulos:
- `dpb-middleware`: o middleware (Broker, Invoker, Requestor, Lookup, plug-ins HTTP e TCP, ciclo de vida, interceptors). Guia dos padrões e exemplos HTTP em [docs/middleware.md](docs/middleware.md). É embutido nos três JARs pelo `maven-shade-plugin`.
- `dpb-authorizer`: objetos `payments` (pool) e `fees` (por requisição).
- `dpb-ledger`: objetos `ledger` (estático) e `statement` (por cliente, com passivação).

Artefatos executáveis gerados:
- dpb-authorizer/target/dpb-authorizer-1.0.0.jar
- dpb-ledger/target/dpb-ledger-1.0.0.jar

## Execução

Local (precisa de Docker, `uvx` e credenciais AWS para o Bedrock):

```bash
make          # ou make build: compila com os testes, gera .run/dev.env e poe server1 server2 no /etc/hosts (pede sudo se faltar)
make run      # sobe infra, legado e microsservicos e mostra o que ficou no ar, com portas e logs
make stop     # derruba tudo que o make run subiu (os conteineres do Docker continuam)
```

O `make run` sobe nesta ordem, cada um só depois de quem ele chama estar no ar: `docker compose` (Vault, Postgres/pgvector, Redis, Zipkin, Prometheus :9091, Grafana :3000) e os segredos no Vault, os 2 Eureka, o Config Server, o ledger com o Lookup, o authorizer, a validação (o Lambda local), o MCP Server, o dpb-ai, os 2 orchestrators e por último o API Gateway. Zera a memória do chat e termina com um pagamento de ponta a ponta. Recusa subir se alguma porta estiver ocupada (por exemplo, o túnel da cloud). Os logs ficam em `.run/`.

## Chamadas locais ao legado

Só no ambiente local os nós são chamados direto. Na AWS a única entrada é o API Gateway (`:8000`), e o JMeter fica em `scripts/demo/jmeter/` (ver [scripts/demo/README.md](scripts/demo/README.md)).

```bash
curl localhost:8082/_lookup                      # onde cada objeto esta
curl -X POST localhost:8081/payments/authorize -d '{"mid":"100202604812345","operation":"PAYMENT","cardNumber":"4111111111111111","expMonth":12,"expYear":2028,"amount":10000,"installments":1}'
curl -H "X-Merchant-Id: 100202604812345" localhost:8082/ledger/balance
```

## Unidade 3: microsserviços Spring

Serviços em volta do legado (12 fatores em [docs/doze-fatores.md](docs/doze-fatores.md), quadro e roteiro em [docs/arquitetura.md](docs/arquitetura.md)):

| Serviço | Porta | Papel |
|---|---|---|
| `dpb-eureka-server` | 8761, 8762 | Discovery em cluster (perfis `server1` e `server2`) |
| `dpb-config-server` | 8888 | Configuração de `dpb-config-repo/` |
| `dpb-api-gateway` | 8000 | Entrada (`/payments`, `/assistant/chat`), rate limit no Redis |
| `dpb-orchestrator` | 8100, 8101 | Orquestração com Resilience4j e Chaos Monkey |
| `dpb-ai` | 8300, 8301 | Spring AI (Bedrock), GraphQL, RAG e cliente MCP |
| `dpb-mcp-server` | 8500 | Ferramentas MCP `saldo`, `extrato` e `cotar_taxa` |
| `dpb-validation-function` | 8400 (local) | Validação do cartão; na AWS roda no Lambda |

Local: `make run` (ver Execução). Com tudo no ar:

```bash
curl -X POST localhost:8000/payments -H 'Content-Type: application/json' -d '{"mid":"100202604812345","operation":"PAYMENT","cardNumber":"5555555555554444","expMonth":12,"expYear":2028,"amount":3300,"installments":1}'
jmeter -n -t scripts/demo/jmeter/carga.jmx -JDURATION=120 -l out.jtl
```

Demonstrações na AWS: [scripts/demo/README.md](scripts/demo/README.md) (scripts numerados e coleção do Insomnia).

Knee e Usable Capacity: `scripts/demo/10-knee.sh` (levanta o rate limit do API Gateway durante a medição e o restaura no fim).

AWS: `cloud/deploy.sh` (Terraform mais deploy dos jars; o Config Server lê o GitHub, então commite `dpb-config-repo/` antes).

## Controle de Instâncias (AWS)

```bash
./scripts/unidade2/manage-authorizers.sh down   # Desliga instâncias do Authorizer para injeção de falha
./scripts/unidade2/manage-authorizers.sh up     # Liga instâncias do Authorizer para validar auto-registro
```
