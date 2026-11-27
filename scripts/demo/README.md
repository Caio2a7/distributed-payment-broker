# Demonstrações da unidade 3

Os scripts leem os IPs do `terraform output` (em `cloud/`) e entram por SSH com `cloud/dpb-key.pem`. Os requests ficam no Insomnia, no projeto `DPB` e na coleção `DPB - Unidade 3`; para importar em outra máquina, use `dpb.insomnia.json`. O Chaos Monkey, o actuator, o GraphQL e o MCP não têm porta pública: o Insomnia chega a eles por `localhost`, com o túnel do `01-tunel.sh` aberto.

| Script | Requisito | O que mostra |
|---|---|---|
| `01-tunel.sh` | — | Túnel SSH para a EC2 apps (`localhost` 8100, 8101, 8300, 8301, 8500). Deixe aberto. |
| `02-preparar.sh` | — | Zera a memória do chat, desliga o Chaos Monkey, mostra a saúde dos serviços e o estado dos circuit breakers. Rode antes de gravar. |
| `03-rate-limit.sh` | 3. API Gateway | 60 pagamentos, 10 por vez: passa a rajada (20) e o resto volta 429. |
| `04-fail-fast.sh` | 4. Config Server | Orchestrator apontando para um Config Server inexistente não sobe. |
| `05-refresh.sh 4000` | 4. Config Server | Muda `dpb.max-amount`, faz push e chama `/actuator/refresh` nos dois orchestrators. Pagamento acima de R$ 40,00 volta 422. Depois rode `05-refresh.sh 5000000`. |
| `06-vault.sh` | 8. Vault | Chaves de `secret/dpb-ai`, sem os valores, e o `dpb-ai` conectado ao Postgres com a senha lida do Vault. |
| `07-jmeter.sh [s]` | 9 a 12 | JMeter com interface, abaixo do Knee: 6 usuários, 8 req/s, 600 s por padrão. |
| `08-caos-orchestrator.sh liga\|desliga` | 9 a 12 | Chaos Monkey nos dois orchestrators: os 5xx sobem no Grafana. |
| `09-caos-ai.sh liga\|desliga` | 9 a 12 | Exceção em toda chamada ao `dpb-ai`: o CB `dpbAi` abre e o fallback responde com `source: local`. O `desliga` fecha o CB. |
| `10-derrubar-instancia.sh` | 9 a 12 | `kill -9` no orchestrator 2: o gateway segue pelo 1 e o systemd religa o 2. |
| `11-knee.sh` / `11-knee.py` | Capacidade | Carga em degraus e cálculo do Knee. Exige levantar o rate limit do gateway antes da medição. |

## Coleção do Insomnia

| Pasta | Requisito | Precisa do túnel |
|---|---|---|
| 01 Pagamentos | 3, 6, 7, 13 | não |
| 02 Assistente | 13 e 14 (memória, MCP próprio, MCP `fetch`, RAG). Rode em ordem, depois do `02-preparar.sh`. | não |
| 03 Eureka | 2 | não |
| 04 Config Server | 4 | não |
| 05 Refresh dinâmico | 4 | sim |
| 06 Resiliência | 9 a 12 | sim |
| 07 Chaos Monkey | 9 a 12 | sim |
| 08 GraphQL do dpb-ai | 5 | sim |
| 09 MCP server próprio | 13 | sim |
| 10 Lambda de validação | 7 | não |
| 11 Observabilidade | 6, 9 a 12 | não |

As variáveis ficam no Base Environment: `infra`, `gateway`, `mid` (o lojista `100202607965432`), `orq1`, `orq2`, `ai`, `mcp` e `lambda`. Se o `terraform apply` trocar o IP da infra, atualize `infra` e `gateway`.

## URLs (EC2 infra 32.200.98.212)

| O quê | URL |
|---|---|
| API Gateway (público) | `http://32.200.98.212:8000/payments` e `/assistant/chat` (cabeçalho `X-Merchant-Id`) |
| Eureka | `http://32.200.98.212:8761` e `:8762` |
| Config Server | `http://32.200.98.212:8888/dpb-orchestrator/default` |
| Grafana | `http://32.200.98.212:3000`, dashboard "DPB - Unidade 3" |
| Zipkin | `http://32.200.98.212:9411` |
| Prometheus | `http://32.200.98.212:9091` |
| Lambda | `https://x757cpf6ygxa6jwznuqk57tobm0mmvbz.lambda-url.us-east-1.on.aws/` |
| Actuator, Chaos Monkey | `http://localhost:8100` e `:8101` (com o túnel) |
| GraphQL | `http://localhost:8300/graphql` (com o túnel) |
| MCP | `http://localhost:8500/mcp` (com o túnel) |

Com exceção do gateway e do Lambda, as portas só abrem para o IP de administrador (`admin_cidr` do Terraform).
