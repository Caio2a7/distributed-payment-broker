# Arquitetura da unidade 3 e roteiro da apresentação

## Quadro

```mermaid
flowchart LR
    jm[JMeter / curl] -->|HTTP :8000| gw

    subgraph infra[EC2 infra 10.0.1.20]
        gw[dpb-api-gateway<br/>rate limit Redis]
        eu1[eureka server1 :8761] <--> eu2[eureka server2 :8762]
        cfg[dpb-config-server :8888]
        vault[(Vault)]
        pg[(Postgres + pgvector)]
        redis[(Redis)]
        obs[Prometheus / Grafana / Zipkin]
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
        leg[DPB unidade 2<br/>gateway, authorizer, ledger]
    end

    lambda[AWS Lambda<br/>dpb-validation-function]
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

Os IPs públicos mudam a cada `terraform apply`; veja `terraform output` em `cloud/`. Abaixo, `INFRA` é o IP público da EC2 infra e `APPS` o da EC2 apps.

## Roteiro dos 50 minutos

| Tempo | Item | O que mostrar |
|---|---|---|
| 0-3 | Abertura | Este quadro e os fluxos de pagamento e do assistente (`TO-DO.md`, "Arquitetura proposta"). |
| 3-6 | 1. 12 fatores | `docs/doze-fatores.md`. |
| 6-9 | 2. Eureka em cluster | `http://INFRA:8761` e `:8762`: os dois peers e as 2 instâncias de orchestrator e de dpb-ai. |
| 9-12 | 3. API Gateway | `dpb-api-gateway/src/main/resources/application.yml`: rotas `lb://` e `RequestRateLimiter`; 40 requisições paralelas dão 429. |
| 12-16 | 4. Config Server | Fail-fast (serviço sem Config Server sai com `ConfigClientFailFastException`); refresh: mudar `dpb.max-amount` em `dpb-config-repo`, push, `POST /actuator/refresh` nos dois orchestrators, pagamento acima do novo limite volta 422. |
| 16-19 | 5. GraphQL | `dpb-ai/src/main/resources/graphql/`, `riskAssessment` e `chat`; cliente `HttpGraphQlClient` no orchestrator. |
| 19-22 | 6. HTTP Interface e tracing | Clientes `@HttpExchange`; no Zipkin (`http://INFRA:9411`), um trace de pagamento acima de R$ 1.000 atravessa gateway, orchestrator e dpb-ai. |
| 22-24 | 7. Serverless | Lambda `dpb-validation-function`; cartão inválido volta 422 sem chegar ao legado. |
| 24-26 | 8. Vault | `vault kv get secret/dpb-ai` no container `dpb-vault`; o `dpb-ai` lê a senha do Postgres por Spring Cloud Vault. |
| 26-40 | 9 a 12. Resiliência | Roteiro de caos abaixo, com o Grafana (`http://INFRA:3000`, dashboard "DPB - Unidade 3") aberto. |
| 40-47 | 13 e 14. Spring AI | Assistente: saldo, extrato e taxa (MCP próprio), PTAX (MCP de terceiro `fetch`), política de estorno (RAG), nome lembrado (memória). Pagamento acima de R$ 1.000 com `source: llm`. |
| 47-50 | Capacidade | Knee em 12 usuários (cerca de 92 req/s), Usable Capacity cerca de 93 req/s; gargalo é a concorrência do Lambda (10). Tabela no `TO-DO.md`, T26; scripts `scripts/knee.sh` e `scripts/knee.py`. |

### Roteiro de caos (itens 9 a 12)

1. JMeter abaixo do Knee: `jmeter -n -t scripts/dpb-u3-load-test.jmx -JHOST=INFRA -JTHREADS=6 -JDURATION=300 -JRPM=480 -l demo.jtl`. Grafana: 0% de 5xx e todos os circuit breakers FECHADOS.
2. Liga o Chaos Monkey nos orchestrators (SSH na EC2 apps): `for p in 8100 8101; do curl -s -X POST localhost:$p/actuator/chaosmonkey/enable; done`. Os erros 5xx sobem para cerca de 16%.
3. Circuit breaker abrindo: no `dpb-ai`, `curl -s -X POST localhost:8300/actuator/chaosmonkey/assaults -H 'Content-Type: application/json' -d '{"level":1,"latencyActive":false,"exceptionsActive":true}'` (e em 8301), depois `enable`. Pagamentos acima de R$ 1.000 passam pela regra local (fallback, `source: local`) e o painel do `dpbAi` vai para ABERTO.
4. Desliga tudo com `disable` e restaura o ataque do `dpb-ai` com `{"level":5,"latencyActive":true,"exceptionsActive":true}`. Os erros caem a 0 e o `dpbAi` passa por MEIO ABERTO até FECHADO.
5. Derrubada de instância: `sudo kill -9 $(systemctl show -p MainPID --value dpb-orchestrator2)`; o Eureka tira a instância, o gateway segue pela outra e o systemd a religa.

Antes de gravar, zere a memória do chat: `docker exec dpb-postgres psql -U dpb -d dpb -c "delete from spring_ai_chat_memory"` na EC2 infra.
