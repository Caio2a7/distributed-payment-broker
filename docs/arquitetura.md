# Arquitetura da unidade 3 e roteiro da apresentação

## Quadro

```mermaid
flowchart LR
    jm[JMeter / curl] -->|HTTP :8000| gw

    subgraph gwbox[EC2 api-gateway 10.0.1.40]
        gw[dpb-api-gateway<br/>rate limit Redis]
        redis[(Redis)]
    end

    subgraph infra[EC2 infra 10.0.1.20: plataforma]
        eu1[eureka server1 :8761] <--> eu2[eureka server2 :8762]
        cfg[dpb-config-server :8888]
        vault[(Vault)]
        obs[Prometheus / Grafana / Zipkin]
    end

    subgraph dados[EC2 dados 10.0.1.50]
        pg[(Postgres + pgvector)]
    end

    subgraph apps[EC2 apps 10.0.1.30]
        orc1[dpb-orchestrator :8100]
        orc2[dpb-orchestrator :8101]
        ai1[dpb-ai :8300]
        ai2[dpb-ai :8301]
        mcp[dpb-mcp-server :8500]
        fetch[mcp-server-fetch<br/>stdio]
    end

    subgraph legacy[EC2 legado 10.0.1.10]
        leg[DPB unidade 2<br/>broker do middleware, authorizer, ledger]
    end

    lambda[AWS Lambda<br/>dpb-validation]
    bedrock[Amazon Bedrock<br/>Nova 2 Lite + Titan Embed V2]
    bcb[API PTAX do BCB]

    gw -->|lb://dpb-orchestrator| orc1 & orc2
    gw --- redis
    orc1 & orc2 -->|HTTP Interface<br/>Retry + CB| lambda
    orc1 & orc2 -->|GraphQL lb://dpb-ai<br/>Retry + CB + RateLimiter + Bulkhead| ai1 & ai2
    orc1 & orc2 -->|HTTP Interface<br/>CB + Bulkhead| leg
    ai1 & ai2 -->|MCP Streamable HTTP| mcp
    ai1 & ai2 -->|MCP stdio| fetch
    fetch --> bcb
    mcp -->|HTTP Interface| leg
    ai1 & ai2 --> bedrock
    ai1 & ai2 -->|memória + vetores| pg
    ai1 & ai2 -->|senha do banco| vault
    cfg -.->|Git| gh[GitHub dpb-config-repo]
```

Omitidas do diagrama para não poluir: gateway, orchestrator e dpb-ai registram no Eureka; todos os serviços Spring leem a configuração do Config Server (fail-fast); todos exportam métricas ao Prometheus e spans ao Zipkin.

Os IPs públicos mudam a cada `terraform apply`; veja `terraform output` em `cloud/`. Abaixo, `GATEWAY` é o IP público da EC2 api-gateway, `INFRA` o da EC2 infra e `APPS` o da EC2 apps.

## Fluxo do pagamento (é o caminho que o JMeter exercita)

1. O JMeter envia `POST /payments` ao `dpb-api-gateway`.
2. O Gateway encaminha para `lb://dpb-orchestrator`, com balanceamento pelo Eureka.
3. O Gateway aplica o rate limiter do servidor (Redis, 429 se estourar).
4. O orchestrator chama o Lambda de validação via HTTP Interface, com Retry (backoff exponencial) e CircuitBreaker. Sem fallback: com o Lambda fora, responde 503 (validar localmente esconderia a falha).
5. O orchestrator chama o `dpb-ai` via GraphQL (`riskAssessment`), protegido por Retry, CircuitBreaker, RateLimiter (cliente) e Bulkhead. Fallback: score calculado por regra local.
6. O orchestrator chama o legado (`/payments/authorize`) via HTTP Interface, com CircuitBreaker e Bulkhead. Não pode ter retry, porque repetir duplicaria o crédito. Com o circuito aberto, responde 503.
7. A resposta volta ao JMeter.

## Fluxo do assistente (para a demo dos itens 13 e 14)

1. Chega um `POST /assistant/chat`, com o cabeçalho do lojista, pelo Gateway até o orchestrator.
2. O orchestrator chama o `dpb-ai` via GraphQL (`chat`).
3. O `ChatClient` do `dpb-ai` combina três coisas:
   - Chat Memory em JDBC, com o id da conversa igual ao id do lojista;
   - RAG no pgvector, sobre as políticas de taxa, estorno e recusa;
   - ferramentas MCP: as do `dpb-mcp-server` (saldo, extrato, cotação de taxa) e as do MCP de terceiro.

## Roteiro dos 50 minutos

| Tempo | Item | O que mostrar |
|---|---|---|
| 0-3 | Abertura | Este quadro e os fluxos de pagamento e do assistente (abaixo). |
| 3-6 | 1. 12 fatores | `docs/doze-fatores.md`. |
| 6-9 | 2. Eureka em cluster | `http://INFRA:8761` e `:8762`: os dois peers e as 2 instâncias de orchestrator e de dpb-ai. |
| 9-12 | 3. API Gateway | `dpb-api-gateway/src/main/resources/application.yml`: rotas `lb://` e `RequestRateLimiter`; `scripts/demo/03-rate-limit.sh` dá 429. |
| 12-16 | 4. Config Server | Fail-fast com `04-fail-fast.sh`; refresh com `05-refresh.sh 4000` (muda `dpb.max-amount`, push e `/actuator/refresh`) e pagamento acima do novo limite volta 422; `05-refresh.sh 5000000` restaura. |
| 16-19 | 5. GraphQL | `dpb-ai/src/main/resources/graphql/`, `riskAssessment` e `chat`; cliente `HttpGraphQlClient` no orchestrator. |
| 19-22 | 6. HTTP Interface e tracing | Clientes `@HttpExchange`; no Zipkin (`http://INFRA:9411`), um trace de pagamento acima de R$ 1.000 atravessa gateway, orchestrator e dpb-ai. |
| 22-24 | 7. Serverless | Lambda `dpb-validation` (módulo `dpb-validation-function`); cartão inválido volta 422 sem chegar ao legado. |
| 24-26 | 8. Vault | `06-vault.sh`: chaves de `secret/dpb-ai` e o `dpb-ai` lendo a senha do Postgres por Spring Cloud Vault. |
| 26-40 | 9 a 12. Resiliência | Roteiro de caos abaixo, com o Grafana (`http://INFRA:3000`, dashboard "DPB - Unidade 3") aberto. |
| 40-47 | 13 e 14. Spring AI | Assistente: saldo, extrato e taxa (MCP próprio), PTAX (MCP de terceiro `fetch`), política de estorno (RAG), nome lembrado (memória). Pagamento acima de R$ 1.000 com `source: llm`. |
| 47-50 | Capacidade | Knee em 12 usuários (cerca de 92 req/s), Usable Capacity cerca de 93 req/s; gargalo é a concorrência do Lambda (10). Tabela abaixo; `scripts/demo/10-knee.sh`. |

### Roteiro de caos (itens 9 a 12)

Scripts em `scripts/demo/` (detalhes no [README](../scripts/demo/README.md)), com o Grafana aberto.

1. `07-jmeter.sh`: 8 usuários, abaixo do Knee; Summary Report com 0% de erro e todos os circuit breakers FECHADOS.
2. `08-chaos-monkey.sh`: Chaos Monkey de exceções no `dpb-ai` e legado parado até `dpbAi` (com fallback por regra local) e `legacy` abrirem; depois o Lambda sem concorrência abre `validation`. Os 6 CBs ficam ABERTOS.
3. `09-parar-chaos-monkey.sh`: Lambda liberado, legado religado e caos desligado; os erros caem a 0 e os 6 CBs passam por MEIO ABERTO até FECHADO.

Antes de gravar, rode `02-preparar.sh` (zera a memória do chat e desliga o caos).

## Knee e Usable Capacity (AWS, 04/12)

Medição em degraus de 60 s com `scripts/demo/10-knee.sh`; o rate limit do gateway sobe só durante a medição. O plano atual (`jmeter/knee.jmx`) sobe de 2 a 18 usuários, mais 2 a cada 20 s, e o tearDown "Knee e Usable Capacity" calcula a mesma tabela no próprio JMeter.

| Usuários | Vazão (req/s) | Média (ms) | p95 (ms) | Erros |
|---|---|---|---|---|
| 8 | 58,8 | 135 | 239 | 0% |
| 10 | 74,8 | 133 | 188 | 0,88% (fingerprint repetido pelo próprio teste) |
| 12 | 92,2 | 129 | 235 | 0% |
| 14 | 93,3 | 148 | 325 | 0,04% |
| 16 | 139,0 | 114 | 142 | 45,9% (503) |
| 18 | 25,5 | 346 | 730 | 28,6% (503) |

Knee: 12 usuários, cerca de 92 req/s (em 14 a vazão para de crescer e a latência sobe). Usable Capacity: cerca de 93 req/s. Gargalo: a conta limita o Lambda a 10 execuções simultâneas; acima disso ele devolve 429, o CB `validation` abre e o orchestrator responde 503.
