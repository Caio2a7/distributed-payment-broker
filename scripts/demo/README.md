# Demonstrações da unidade 3

Os scripts leem os IPs do `terraform output` (em `cloud/`) e entram por SSH com `cloud/dpb-key.pem`. Os requests ficam no Insomnia em duas coleções: `DPB (cloud)` (`dpb-cloud.insomnia.json`, aponta para a AWS) e `DPB (localhost)` (`dpb-localhost.insomnia.json`, aponta para o `make run` na máquina). Na cloud, o GraphQL e o MCP não têm porta pública: o Insomnia chega a eles por `localhost`, com o túnel do `tunnel.sh start` aberto.

| Script | Requisito | O que mostra |
|---|---|---|
| `tunnel.sh start` | — | Abre em segundo plano o túnel SSH para a EC2 apps (`localhost` 8100, 8101, 8300, 8301, 8500) e espera responder. `tunnel.sh stop` fecha. |
| `02-preparar.sh` | — | Zera a memória do chat, desliga o Chaos Monkey, mostra a saúde dos serviços e o estado dos circuit breakers. Rode antes de gravar. |
| `03-rate-limit.sh` | 3. API Gateway | 60 pagamentos ao mesmo tempo: passa a rajada (20) e o resto volta 429. |
| `04-fail-fast.sh` | 4. Config Server | Orchestrator apontando para um Config Server inexistente não sobe. |
| `05-refresh.sh 4000` | 4. Config Server | Muda `dpb.max-amount`, faz push e chama `/actuator/refresh` nos dois orchestrators. Pagamento acima de R$ 40,00 volta 422. Depois rode `05-refresh.sh 5000000`. |
| `06-vault.sh` | 8. Vault | Chaves de `secret/dpb-ai`, sem os valores, e o `dpb-ai` conectado ao Postgres com a senha lida do Vault. Copia o token para a área de transferência: cole na UI do Vault (`:8200/ui`, Method Token). |
| `07-jmeter.sh` | 9 a 12 | JMeter com interface (`jmeter/carga.jmx`): 8 usuários (acima de 5 e abaixo do Knee de 12), 8 req/s, 15 min. Summary Report com 0% de erro, gráfico de requisições por segundo (verde sucesso, vermelho falha); a árvore "Erros" mostra só as falhas. |
| `chaos.sh start` | 9 a 12 | Sobe o JMeter sem interface (`jmeter/carga.jmx`, 8 usuários) e espera 30 s com 0% de erro. Depois liga o Chaos Monkey de exceções nos dois `dpb-ai` e os dois `dpb-authorizer` do legado parados, até `dpbAi` e `legacy` abrirem; depois o Lambda fica sem concorrência (429) e `validation` abre. Termina com os 6 CBs ABERTOS. |
| `chaos.sh stop` | 9 a 12 | Libera o Lambda, religa o legado e desliga o Chaos Monkey; espera os 6 CBs passarem por MEIO ABERTO até FECHADO e para o JMeter 15 s depois. |
| `knee.sh` | 12. Capacidade | JMeter com interface (`jmeter/knee.jmx`): um grupo sobe de 2 a 18 usuários, mais 2 a cada 20 s, com gráfico de requisições por segundo. No fim, o tearDown "Knee e Usable Capacity" agrupa as amostras por usuários ativos e mostra a tabela, o Knee e a Usable Capacity em "Resultado do Knee". Levanta o rate limit do gateway antes e o restaura ao fechar o JMeter. |

Os scripts do JMeter repassam argumentos extras ao `jmeter` (ex.: `07-jmeter.sh -JTHREADS=10`; `-n` roda sem interface).

## Vídeo de resiliência (fluxo do enunciado)

1. `02-preparar.sh`; abra o Grafana (`http://32.200.98.212:3000`, dashboard "DPB - Unidade 3", últimos 10 min).
2. `chaos.sh start`: sobe a carga sozinho; nos primeiros 30 s o Grafana mostra 0% de erro, 6 CBs FECHADOS e 6 instâncias no ar. Depois, no Grafana, taxa de erro 5xx sobe, aparecem fallback e fast-fail e os 6 CBs ficam ABERTOS.
3. `chaos.sh stop`: a taxa de erro cai a 0, os 6 CBs voltam a FECHADO e a carga para.

## Coleção do Insomnia

Três pastas em cada coleção:

- **PAGAMENTOS:** um aprovado (o valor muda a cada segundo, então pode repetir sem cair no duplicado), um recusado pela IA por risco alto (R$ 45.000 em 12x, volta REVIEW) e um recusado pelo Lambda (cartão inválido, 422).
- **CHAT:** memória (diz e lembra o nome), RAG (estorno), MCP próprio (saldo e taxa) e MCP de terceiro (dólar). Rode na ordem, depois do `02-preparar.sh`.
- **INTERNO:** GraphQL do dpb-ai, Eureka e a lista de ferramentas do MCP Server. Na cloud, GraphQL e MCP precisam do túnel.

As variáveis ficam no Base Environment: `gateway`, `eureka`, `ai`, `mcp` e `mid` (o lojista `100202607965432`). Se o `terraform apply` trocar os IPs, atualize `gateway` e `eureka` na `DPB (cloud)`.

## URLs (EC2 infra 32.200.98.212, API Gateway 3.238.78.42)

| O quê | URL |
|---|---|
| API Gateway (público) | `http://3.238.78.42:8000/payments` e `/assistant/chat` (cabeçalho `X-Merchant-Id`) |
| Eureka | `http://32.200.98.212:8761` e `:8762` |
| Config Server | `http://32.200.98.212:8888/dpb-orchestrator/default` |
| Grafana | `http://32.200.98.212:3000`, dashboard "DPB - Unidade 3" |
| Zipkin | `http://32.200.98.212:9411` |
| Prometheus | `http://32.200.98.212:9091` |
| Lambda | `https://x757cpf6ygxa6jwznuqk57tobm0mmvbz.lambda-url.us-east-1.on.aws/validate` |
| Actuator, Chaos Monkey | `http://localhost:8100` e `:8101` (com o túnel) |
| GraphQL | `http://localhost:8300/graphql` (com o túnel) |
| MCP | `http://localhost:8500/mcp` (com o túnel) |

Com exceção do gateway e do Lambda, as portas só abrem para o IP de administrador (`admin_cidr` do Terraform).
