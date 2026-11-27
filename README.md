# Distributed Payment Broker (DPB)

Sistema distribuído de intermediação de pagamentos sobre um middleware próprio de objetos remotos (Remoting Patterns), com balanceamento Round-Robin, leases e suporte concorrente a HTTP/JSON (8080), TCP (9090), UDP (9090) e gRPC (50051).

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
- `BROKER_HOST`: Endereço IP do Broker central do middleware (padrão local: `127.0.0.1` ou IP público da AWS)
- `AWS_ACCESS_KEY_ID` e `AWS_SECRET_ACCESS_KEY`: Chaves de acesso AWS para gerenciar instâncias
- `AWS_REGION`: Região da AWS (padrão: `us-east-1`)

## Compilação

Execute a compilação a partir da raiz do repositório:

```bash
make
```

Equivale a `make build` ou `mvn clean package` (roda também os testes do middleware).

Módulos:
- `dpb-middleware`: o middleware (Broker, Invoker, Requestor, Lookup, plug-ins HTTP/TCP/UDP, ciclo de vida, interceptors). Detalhes, API HTTP e protocolo em [docs/middleware.md](docs/middleware.md). É embutido nos três JARs pelo `maven-shade-plugin`.
- `dpb-broker`: Broker central sem objetos próprios; plug-ins + Lookup (e o plug-in gRPC). Não é API Gateway: o único API Gateway é o `dpb-api-gateway` (unidade 3).
- `dpb-authorizer`: objetos `payments` (pool) e `fees` (por requisição).
- `dpb-ledger`: objetos `ledger` (estático, Singular Update Queue) e `statement` (por cliente, com passivação).

Artefatos executáveis gerados:
- dpb-broker/target/dpb-broker-1.0.0.jar
- dpb-authorizer/target/dpb-authorizer-1.0.0.jar
- dpb-ledger/target/dpb-ledger-1.0.0.jar

## Execução

Para subir e parar tudo localmente:

```bash
make run
make stop
```

`make run` inicia broker, ledger e authorizer em segundo plano (compila antes se os JARs não existirem). Os logs ficam em `.run/`.

Para iniciar manualmente, use terminais separados na seguinte ordem:

1. Broker central (inicializa as portas 8080, 9090 e 50051):
```bash
java -jar dpb-broker/target/dpb-broker-1.0.0.jar
```

2. Ledger (nó contábil stateful com fila sequencial):
```bash
java -jar dpb-ledger/target/dpb-ledger-1.0.0.jar
```

3. Instâncias do Authorizer (motores de autorização stateless):
```bash
java -jar dpb-authorizer/target/dpb-authorizer-1.0.0.jar
```

## Testes com JMeter

Os planos de teste da unidade 2 ficam em `scripts/unidade2/`:

- Teste de carga contínua para apresentação e resiliência (6 threads, 6s ramp-up):
```bash
jmeter -t scripts/unidade2/dpb-load-test.jmx
```

- Teste de capacidade (medição de Knee e Usable Capacity):
```bash
jmeter -n -t scripts/unidade2/dpb-metrics-test.jmx -Jthreads=20 -Jrampup=5 -Jloops=5 -l resultado.jtl
```

- Chamadas HTTP diretas (exemplos completos em `docs/middleware.md`):
```bash
curl -X POST localhost:8080/payments/authorize -d '{"mid":"100202604812345","operation":"PAYMENT","cardNumber":"4111111111111111","expMonth":12,"expYear":2028,"amount":10000,"installments":1}'
curl "localhost:8080/ledger/balance?mid=100202604812345"
curl localhost:8080/_lookup
```

- Cliente manual para testes pontuais de cada protocolo (`--host 127.0.0.1` para ignorar o `.env`):
```bash
python3 scripts/unidade2/pay.py -p http
python3 scripts/unidade2/pay.py -p tcp
python3 scripts/unidade2/pay.py -p udp
python3 scripts/unidade2/pay.py -p grpc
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

Local (precisa de Docker, `uvx` e credenciais AWS para o Bedrock). O `make spring` gera os segredos de desenvolvimento em `.run/dev.env`, adiciona `server1 server2` ao `/etc/hosts` se faltar (pede sudo), sobe o `docker compose` (Vault, Postgres/pgvector, Redis, Zipkin, Prometheus :9091, Grafana :3000), grava os segredos no Vault e sobe os serviços:

```bash
make run spring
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
