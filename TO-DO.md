# TO-DO: Trabalho 3 (Unidade 3), AI-Powered Web Application

- **Spec:** `~/media/Downloads/Unidade_3.pdf`.
- **Apresentação:** terça-feira, 08/12/2026, com 50 min. Restam 4 dias.
- **Foco:** arquitetura e implementação distribuída. Sem front-end.

## Resumo da spec

- Java + Spring, em microsserviços, seguindo os 12 fatores e os padrões do Richardson (*Microservices Patterns*).
- No mínimo 3 microsserviços:
  - **MS1:** coordenador, com os padrões de resiliência; fala com o MS2 via GraphQL.
  - **MS2:** IA com Spring AI (Chat Memory, RAG, MCP próprio e MCP de terceiro).
  - **MS3:** função Serverless (AWS Lambda).
- Infraestrutura: Spring Cloud Gateway, Eureka em cluster, Config Server com Git, Vault, HTTP Interface, observabilidade e Chaos Monkey.
- Transporte TCP, aplicação HTTP.
- Deploy na AWS; teste de carga com JMeter, medindo Knee e Usable Capacity.

## Critérios de nota

- **12 fatores (0,5):** item 1 da arguição.
- **Gateway, Config, Eureka, Vault, HTTP Interface, GraphQL e Serverless (4,5):** itens 2 a 8.
- **Resiliência com observabilidade (3,0):** itens 9 a 12.
- **Spring AI, com Chat Memory, RAG e MCP (2,0):** itens 13 e 14.

## Roteiro obrigatório da demo

1. JMeter com mais de 5 usuários e abaixo do Knee: o Summary Report mostra 0 erros.
2. Liga o Chaos Monkey e derruba instâncias: os erros sobem.
3. Desliga o Chaos Monkey e restaura as instâncias: os erros caem.
4. Durante todo o roteiro, um dashboard mostra o estado dos circuit breakers. Sem ele, o critério 3 perde nota.

---

## Decisões tomadas

- **D1. O DPB da unidade 2 vira o sistema legado.** Ele continua intacto, com middleware, gateway, authorizer e ledger, e o MS1 o integra por HTTP. Todos os módulos, antigos e novos, ficam no mesmo nível da raiz, com prefixo `dpb-`, no mesmo reactor Maven.
- **D2. Os nomes dos serviços novos começam com `dpb-`.**
- **D3. Authorizer e ledger não mudam.**
  - O MS1 chama o plug-in HTTP do gateway legado (`POST /payments/authorize`) via HTTP Interface. O legado continua autorizando, creditando o saldo e gravando o extrato.
  - O MCP próprio consulta o legado para saldo, extrato e cotação de taxa.
  - O legado não se registra no Eureka, porque não é Spring. O endereço dele fica no Config Server, como recurso anexado (fator IV).
- **D4. Risco em duas faixas, mais um assistente.**
  - Todo pagamento passa pelo `dpb-ai` (`riskAssessment` via GraphQL).
  - **Abaixo do limite** (ex.: R$ 1.000, valor no Config Server): score por regras fixas, em milissegundos, sem LLM. É o tráfego do JMeter.
  - **Acima do limite:** o LLM decide aprovar, revisar ou negar, usando o histórico do lojista (MCP) e as regras antifraude (RAG).
  - O orchestrator espera no máximo `dpb.risk-timeout-ms` (6 s; o caminho LLM leva de 2 a 4 s) e cai na regra local. Se o LLM demorar ou o `dpb-ai` cair, o pagamento segue sem erro.
  - **Assistente do lojista** em chat (Chat Memory + RAG + MCP), fora do caminho de carga.
  - Motivo: antifraude real não espera um LLM em todo pagamento. A análise reforçada fica só para valores altos.
- **D5. O LLM vem do Amazon Bedrock**, pago com os créditos da sua conta AWS.
  - Spring AI tem suporte ao Bedrock: o chat usa o starter `bedrock-converse` e os embeddings usam o Amazon Titan Embeddings V2.
  - **Chat e risco:** Amazon Nova 2 Lite, com o id `us.amazon.nova-2-lite-v1:0` (perfil de inferência dos EUA, que cobre `us-east-1`). É barato e rápido, e não exige formulário, ao contrário dos modelos da Anthropic no Bedrock.
  - **Embeddings:** Amazon Titan Text Embeddings V2 (`amazon.titan-embed-text-v2:0`).
  - Desde out/2025 os modelos serverless do Bedrock vêm liberados por padrão.
- **D6. As versões seguem as dos slides.**
- **D7. Haverá um MCP próprio, o `dpb-mcp-server`.** Ele é um servidor MCP sobre HTTP (Streamable HTTP), com 3 ferramentas: saldo, extrato e cotação de taxa.
- **D11. O MCP de terceiro é o `mcp-server-fetch`, oficial do projeto Model Context Protocol** (repositório `modelcontextprotocol/servers`, licença MIT).
  - O `dpb-ai` o executa por stdio com `uvx mcp-server-fetch`. Não precisa de chave.
  - Uso: o assistente consulta a PTAX do dólar na API Olinda do Banco Central. O `GuardedToolCallback` só deixa buscar hosts do BCB (`dpb.ai.fetch-allowed-hosts`), por isso o `--ignore-robots-txt` é aceitável.
  - Foi escolhido em vez dos MCPs comunitários da BrasilAPI porque é mantido pelo próprio projeto MCP, o que é mais fácil de defender e menos arriscado.
- **D8. Resiliência com Resilience4j no orchestrator; rate limit do servidor no API Gateway com Redis** (slides de Resiliência, parte 2).
  - Servidor: `RequestRateLimiter` do Spring Cloud Gateway (token bucket no Redis, por IP, responde 429). Valores em `RATE_LIMIT_REPLENISH` e `RATE_LIMIT_BURST`.
  - Cliente: anotações na ordem padrão `Retry(CircuitBreaker(RateLimiter(Bulkhead(chamada))))`; o prazo é o `block(timeout)` da chamada, sem TimeLimiter (que exigiria retorno assíncrono).
- **D10. AWS na conta pessoal, sem AWS Academy** (confirmado com o professor). A EC2 acessa o Bedrock por perfil IAM, sem chave de acesso.
- **D12. 3 EC2s, todas de tipos elegíveis ao plano grátis.** Contas criadas a partir de 15/07/2025 podem usar t3.micro, t3.small, t4g.micro, t4g.small, c7i-flex.large e m7i-flex.large.
  - **`legacy` (t3.small, 2 GB):** gateway, ledger e authorizer da unidade 2, como serviços systemd, iguais aos do trabalho 1.
  - **`infra` (m7i-flex.large, 8 GB):** Eureka x2, Config Server e `dpb-api-gateway`, como serviços systemd; Vault, Postgres com pgvector, Prometheus, Grafana e Zipkin via `docker run`, sem compose.
  - **`apps` (m7i-flex.large, 8 GB):** orchestrator x2, `dpb-ai` x2 e `dpb-mcp-server`, em portas diferentes. Duas instâncias de cada serviço bastam para o Chaos Monkey derrubar uma sem derrubar o serviço.
  - Separar as aplicações da infraestrutura evita que o Prometheus e o Postgres distorçam o Knee.
- **D13. Config Server lê uma pasta `dpb-config-repo/` deste mesmo repositório**, com refresh manual por `POST /actuator/refresh`. Sem Spring Cloud Bus, porque ele exigiria RabbitMQ ou Kafka. Muda se os slides mostrarem outro jeito.
- **D14. Vault em modo dev, via Docker**, com os segredos gravados por um script na subida: senha do Postgres (o HMAC é interno ao legado). O Bedrock não usa chave, porque a EC2 `apps` tem perfil IAM. Muda se os slides mostrarem outro jeito.
- **D9. A AWS parte do `cloud/` do trabalho 1:**
  - mesma VPC, subnet, NACL, security groups e chave SSH gerada;
  - AMI Amazon Linux 2023 com Java 21 via `user_data`;
  - deploy de cada jar como serviço systemd pelo `deploy.sh`.

---

## Arquitetura proposta

### Serviços novos (unidade 3)

- **`dpb-eureka-server`** (2 instâncias, perfis `peer1` e `peer2`): Discovery Service em cluster.
- **`dpb-config-server`:** configuração centralizada, lida de um repositório Git.
- **`dpb-api-gateway`:** Spring Cloud Gateway, porta de entrada do JMeter. O nome evita confusão com o `dpb-gateway` legado.
- **`dpb-orchestrator` (MS1, 2 instâncias):** coordenador; concentra Resilience4j e Chaos Monkey.
- **`dpb-ai` (MS2, 2 instâncias):** Spring AI e GraphQL, com análise de risco e assistente do lojista.
- **`dpb-mcp-server`:** MCP próprio; suas ferramentas consultam o legado.
- **`dpb-validation-function` (MS3):** AWS Lambda que valida o pagamento (Luhn, bandeira, validade, limites e normalização). É o caso que a spec descreve: transformação de dados e validação curta e sem estado. A taxa continua no legado, então não há código duplicado.

### Infraestrutura de terceiros

- Vault (modo dev).
- PostgreSQL com pgvector: um container só, que guarda a memória do chat e os vetores do RAG.
- Redis (rate limit do API Gateway), Prometheus, Grafana e Zipkin.
- `mcp-server-fetch`, processo filho do `dpb-ai`.

### Fluxo do pagamento (é o caminho que o JMeter exercita)

1. O JMeter envia `POST /payments` ao `dpb-api-gateway`.
2. O Gateway encaminha para `lb://dpb-orchestrator`, com balanceamento pelo Eureka.
3. O Gateway aplica o rate limiter do servidor (Redis, 429 se estourar).
4. O orchestrator chama o Lambda de validação via HTTP Interface, com Retry (backoff exponencial) e CircuitBreaker. Sem fallback: com o Lambda fora, responde 503 (validar localmente esconderia a falha).
5. O orchestrator chama o `dpb-ai` via GraphQL (`riskAssessment`), protegido por Retry, CircuitBreaker, RateLimiter (cliente) e Bulkhead. Fallback: score calculado por regra local.
6. O orchestrator chama o legado (`/payments/authorize`) via HTTP Interface, com CircuitBreaker e Bulkhead. Não pode ter retry, porque repetir duplicaria o crédito. Com o circuito aberto, responde 503.
7. A resposta volta ao JMeter.

### Fluxo do assistente (para a demo dos itens 13 e 14)

1. Chega um `POST /assistant/chat`, com o cabeçalho do lojista, pelo Gateway até o orchestrator.
2. O orchestrator chama o `dpb-ai` via GraphQL (`chat`).
3. O `ChatClient` do `dpb-ai` combina três coisas:
   - Chat Memory em JDBC, com o id da conversa igual ao id do lojista;
   - RAG no pgvector, sobre as políticas de taxa, estorno e recusa;
   - ferramentas MCP: as do `dpb-mcp-server` (saldo, extrato, cotação de taxa) e as do MCP de terceiro.

---

## Tarefas, da mais fácil para a mais difícil

Dificuldade vai de 1 (trivial) a 5 (pesada). "Slides" indica o material que você precisa me passar antes de eu começar a tarefa.

### Dificuldade 1

- [ ] **T01. Responder as questões em aberto (fim do arquivo) e mandar os slides.**
- [x] **T03. Esqueleto Maven da unidade 3:** parent com as versões dos slides e um módulo por serviço.
  - Feito: cada serviço é um projeto Boot 4.1.2 + Spring Cloud 2025.1.5 (a 2026.0.0 exige Boot 4.2), listado no `pom.xml` raiz. `make spring` sobe Eureka x2, Config e API Gateway.
  - Depende de: T01.
  - Slides: as versões usadas nas aulas.
- [x] **T04. `dpb-eureka-server` em cluster:** dois peers registrados um no outro, mais o dashboard.
  - Feito: perfis `server1` (8761) e `server2` (8762). Não importa o Config Server, porque o `preferIpAddress` compartilhado quebraria o reconhecimento dos peers. Exige `127.0.0.1 server1 server2` no `/etc/hosts`.
  - Depende de: T03.
  - Slides: Discovery Service.
  - Arguição: item 2.

### Dificuldade 2

- [x] **T05. `dpb-config-server`:** repositório Git, `@RefreshScope` e um valor alterado ao vivo (ex.: o limite de valor do D4).
  - Feito: servidor na 8888 lendo `dpb-config-repo/` do GitHub (`main`); só serve o que estiver commitado. Ao vivo testado: `dpb.max-amount` trocado no repo + `POST /actuator/refresh` no orchestrator muda o limite sem reiniciar (`@ConfigurationProperties` é religado, não precisa de `@RefreshScope`).
  - Depende de: T03.
  - Slides: Config Server.
  - Arguição: item 4.
- [x] **T06. Vault:** guardar a senha do Postgres (o Bedrock usa perfil IAM); ler via Spring Cloud Vault.
  - Feito: `docker-compose.yml` (local) e `scripts/vault-secrets.sh` gravam `secret/dpb-ai`; o `dpb-ai` le usuario e senha do Postgres via Spring Cloud Vault (testado).
  - Depende de: T05.
  - Slides: Vault.
  - Arguição: item 8.
- [x] **T07. `dpb-api-gateway`:** rotas e filtros, `lb://` pelo Eureka; deixar claro se a configuração é estática ou dinâmica.
  - Feito: porta 8000 (a 8080 é do legado). Rota manual `lb://DPB-ORCHESTRATOR` para `/payments/**` e `/assistant/**`, filtro Retry só para GET (POST de pagamento não é idempotente). Estática, no YAML. Rotas em `/actuator/gateway/routes`.
  - Depende de: T04.
  - Slides: API Gateway.
  - Arguição: item 3.
- [x] **T08. HTTP Interface (`@HttpExchange`):** clientes do orchestrator para o Lambda e para o legado, e do MCP server para o legado.
  - Feito: `LegacyClient` e `ValidationClient` no orchestrator (`WebClientAdapter`, como nos slides) e `LegacyClient` no MCP server (`RestClientAdapter`, `@GetExchange`).
  - Depende de: T04.
  - Slides: HTTP Interface.
  - Arguição: item 6.
- [x] **T09. Distributed tracing:** Micrometer Tracing com Zipkin, ou o que os slides usarem, em todos os serviços.
  - Feito: Micrometer Tracing com Brave e exportação para o Zipkin (`ZIPKIN_URL`), amostragem 100%, traceId nos logs. Testado: o Zipkin lista orchestrator, dpb-ai e MCP server. Brave em vez de OpenTelemetry porque a ponte OTel -> Zipkin está deprecada.
  - Depende de: T07.
  - Slides: Observabilidade.
  - Arguição: item 6.
- [x] **T10. Documento dos 12 fatores:** como cada fator é atendido, com o arquivo ou a config que prova.
  - Feito: `docs/doze-fatores.md`.
  - Depende de: quase tudo; fazer no fim.
  - Slides: 12-Factor.
  - Arguição: item 1.

### Dificuldade 3

- [x] **T11. `dpb-orchestrator`:** API de pagamento e de chat, orquestração e integração com o legado.
  - Feito: `POST /payments` (valida, risco no `dpb-ai`, autoriza no legado) e `POST /assistant/chat` (cabeçalho `X-Merchant-Id`). Fallback do risco: regra local, com tempo máximo `dpb.risk-timeout-ms`. REVIEW e DENY não chegam ao legado. Testado pelo API Gateway.
  - Depende de: T04 e T08.
- [x] **T12. GraphQL:** schema e resolvers no `dpb-ai` (`riskAssessment` e `chat`); `HttpGraphQlClient` no orchestrator; GraphiQL para a demo.
  - Feito: schema `graphql/schema.graphqls` no `dpb-ai` (`riskAssessment` query com tipo `input`, `chat` mutation), `@GraphQlExceptionHandler`, GraphiQL ligado, `HttpGraphQlClient` com LoadBalancer no orchestrator. Conferido com os slides; subscription (WebSocket) ficou de fora por não ter uso no fluxo.
  - Depende de: T11.
  - Slides: GraphQL.
  - Arguição: item 5.
- [x] **T13. Métricas:** Actuator, Prometheus e Grafana, com dashboard de circuit breakers, bulkheads e rate limiters.
  - Feito: `/actuator/prometheus` em todos os serviços; Prometheus na 9091 e Grafana na 3000 com o painel "DPB - Unidade 3" provisionado (`observability/`). Testado localmente.
  - Depende de: T07.
  - Slides: Observabilidade.
  - Base dos itens 9 a 12.
- [x] **T14. Retry e Fallback no orchestrator.**
  - Feito: Retry no `dpb-ai` (só falha de conexão, vai para a outra instância) e no Lambda (backoff exponencial); fallback do risco por regra local. Testado com o `dpb-ai` e o Lambda fora.
  - Depende de: T11 e T12.
  - Slides: Resiliência.
  - Arguição: item 10.
- [x] **T15. Circuit Breaker no orchestrator**, com os estados visíveis no Grafana.
  - Feito: CBs `dpbAi`, `validation` e `legacy`; 4xx do legado e rejeição do próprio RateLimiter/Bulkhead não contam como falha. Estado no painel e em `/actuator/circuitbreakers`. Testado.
  - Depende de: T13 e T14.
  - Slides: Resiliência.
  - Arguição: item 11.
- [x] **T16. Rate Limiter no cliente e no servidor, mais Bulkhead** (D8).
  - Feito: cliente `@RateLimiter` (20/s) e `@Bulkhead` (10) para o `dpb-ai`, `@Bulkhead` (50) para o legado; servidor no API Gateway com Redis. Testado: 20 passam e o resto leva 429.
  - Depende de: T14.
  - Slides: Resiliência.
  - Arguição: item 12.
- [x] **T17. Spring AI com Bedrock:** `ChatClient`, análise de risco com saída estruturada e Chat Memory em JDBC.
  - Feito: Bedrock Nova 2 Lite via `ChatClient`; prompts em templates `.st` (`resources/prompts/`) com papel, few-shot e passo a passo (slides de Prompt Engineering); `responseEntity` registra o uso de tokens; Chat Memory JDBC com advisor antes do RAG (slides de Conversational Memory); `SimpleLoggerAdvisor` no lugar do Logbook. Testado: 1,8 a 3,7 s no caminho LLM.
  - Depende de: T12.
  - Slides: Spring AI.
  - Arguição: item 13.
- [x] **T18. Chaos Monkey for Spring Boot** no orchestrator e no `dpb-ai`: ataques e derrubada de instâncias, ligado e desligado via Actuator.
  - Feito: perfil `chaos-monkey` (ativo na AWS, começa desligado): latência de 1 a 3 s em 1 de cada 5 requisições e kill da aplicação por `POST /actuator/chaosmonkey/assaults/runtime/attack` (o systemd repõe). Testado: latência e kill.
  - Depende de: T15.
  - Slides: Chaos Monkey.
  - Arguição: item 9.
- [x] **T19. Plano do JMeter em HTTP passando pelo `dpb-api-gateway`**, com 0 erros em carga normal.
  - Feito: `scripts/dpb-u3-load-test.jmx` (parâmetros `-JHOST -JTHREADS -JDURATION`). Local: 5182 requisições em 60 s, 86 req/s, 0 erros (com o rate limit do gateway aumentado).
  - Depende de: T11.
- [ ] **T20. Vídeos curtos dos itens da arguição**, mais o roteiro de caos completo.
  - Depende de: tudo.
- [x] **T21. Quadro da arquitetura e roteiro dos 50 min.**
  - Feito: `docs/arquitetura.md` (diagrama Mermaid com as 3 EC2, Lambda e Bedrock; roteiro por item da arguição e roteiro de caos com os comandos).
  - Depende de: tudo.

### Dificuldade 4

- [x] **T22. `dpb-validation-function` no Lambda:** Spring Cloud Function ou handler, com URL de invocação; o orchestrator a chama.
  - Feito: Spring Cloud Function (`validate`), jar `-aws` com `FunctionInvoker`; Terraform cria a função java21 e a Function URL. Testado na AWS (04/12): cartão válido e inválido pela Function URL e pelo orchestrator.
  - Depende de: T11.
  - Slides: Serverless / Lambda.
  - Arguição: item 7.
- [x] **T23. RAG:** escrever os documentos de política, ingeri-los com Titan Embeddings no pgvector e ligar o `QuestionAnswerAdvisor`.
  - Feito: `resources/rag/*.md` (taxas, estornos, antifraude), ingestão idempotente na subida, `QuestionAnswerAdvisor` no risco e no assistente. Testado. Segue os slides de Conversational Memory: advisor de memória antes do `QuestionAnswerAdvisor`, conversa `"conversation-" + lojista` e `log-prompt`. O `PromptChatMemoryAdvisor` do slide saiu do Spring AI 2.0; usamos o `MessageChatMemoryAdvisor`. Slides de RAG: ingestão com `TikaDocumentReader` e `TokenTextSplitter`, memória `MessageWindowChatMemory` de 10 mensagens. O template padrão do `QuestionAnswerAdvisor` ("responda só pelo contexto") fazia o modelo recusar ou inventar saldo e PTAX; trocamos por `prompts/rag-context.st`.
  - Depende de: T17.
  - Slides: Spring AI (parte de RAG).
  - Arguição: item 13.
- [x] **T24. `dpb-mcp-server`:** ferramentas de saldo, extrato e cotação de taxa, que consultam o legado.
  - Feito como nos slides: `@Tool` `saldo`, `extrato` e `cotar_taxa` registradas por `MethodToolCallbackProvider`, servidor `SYNC` só com ferramentas. Desvio: Streamable HTTP em `/mcp` no modo stateless no lugar do SSE, que prende a sessão à instância e cai a cada reinício. Extrato novo no legado. Valores também em reais formatados (o LLM errava a conversão de centavos).
  - Depende de: T08.
  - Slides: MCP.
  - Arguição: item 14.
- [x] **T25. `dpb-ai` como cliente MCP:** consome o MCP próprio e o MCP de terceiro.
  - Feito: `SyncMcpToolCallbackProvider` como nos slides; Streamable HTTP para o `dpb-mcp-server` e stdio para o `mcp-server-fetch`. O `GuardedToolCallback` força o mid do lojista autenticado e bloqueia URLs fora do BCB. O risco só enxerga saldo e extrato. Testado com o Bedrock.
  - Depende de: T24.
  - Slides: MCP.
  - Arguição: item 14.
- [x] **T26. Medir Knee e Usable Capacity na AWS.**
  - Feito na AWS (04/12), `scripts/knee.sh` (degraus de 60 s, rate limit do gateway levantado só durante a medição) e `scripts/knee.py`:

    | Usuários | Vazão (req/s) | Média (ms) | p95 (ms) | Erros |
    |---|---|---|---|---|
    | 8 | 58,8 | 135 | 239 | 0% |
    | 10 | 74,8 | 133 | 188 | 0,88% (fingerprint repetido pelo próprio teste) |
    | 12 | 92,2 | 129 | 235 | 0% |
    | 14 | 93,3 | 148 | 325 | 0,04% |
    | 16 | 139,0 | 114 | 142 | 45,9% (503) |
    | 18 | 25,5 | 346 | 730 | 28,6% (503) |

  - Knee: 12 usuários, cerca de 92 req/s (a vazão para de crescer e a latência sobe em 14). Usable Capacity: cerca de 93 req/s.
  - Gargalo: a conta limita o Lambda a 10 execuções simultâneas. Acima disso ele devolve 429, o CB `validation` abre e o orchestrator responde 503 rápido. CloudWatch confirmou o pico de 10 e os throttles.
  - A demo (6 usuários a 8 req/s) fica bem abaixo do Knee. O próprio rate limit do gateway (10 req/s por IP) já mantém um cliente abaixo dele.
  - Depende de: T19 e T27.
  - Slides: capacidade (os do trabalho 1 servem).
- [x] **T28. Ensaiar o roteiro de caos completo** com o dashboard aberto.
  - Feito na AWS (04/12): JMeter 6 threads a 8 req/s; antes 0% de erros (207 ms), Chaos Monkey ligado nos 2 orchestrators 15,8% (559 ms), desligado 0% (154 ms). Ligar/desligar: `POST localhost:8100|8101/actuator/chaosmonkey/enable|disable` via SSH na EC2 `apps`.
  - Depende de: T15, T18 e T27.

### Dificuldade 5

- [x] **T27. Deploy na AWS a partir do `cloud/` (3 EC2s do D12, perfil IAM do Bedrock e instalação do `uv` na EC2 `apps`):**
  - Terraform com as EC2 novas e a infraestrutura de terceiros.
  - Lambda e permissão de acesso ao Bedrock.
  - `deploy.sh` estendido para os jars novos.
  - Feito: `main.tf` com EC2 `infra` e `apps` (m7i-flex.large, IPs fixos 10.0.1.20/30), SGs restritos a `admin_cidr`, perfil IAM do Bedrock, IMDSv2 em todas as instâncias, Lambda de validação com Function URL; legado mantido (gateway, ledger, authorizer x2). `deploy.sh` sobe Vault, Postgres, Redis, Zipkin, Prometheus e Grafana em Docker, Eureka x2, Config, API Gateway, MCP server, orchestrator x2 e dpb-ai x2 (perfil `chaos-monkey`), com o `uvx` pré-aquecido. Aplicado em 04/12 e validado: Eureka com todas as instâncias, pagamento por regra e por LLM, assistente (saldo, extrato, PTAX, memória por lojista), Lambda, Prometheus com os 6 alvos, Zipkin com os 4 serviços, JMeter 0 erros. O Config Server lê o GitHub: mudanças em `dpb-config-repo/` só valem depois do push. Sem o Config Server os serviços não sobem (`configserver:` sem `optional:` e `fail-fast`).
  - Depende de: tudo implementado.

### Cronograma até terça

- **Sexta (04/12):** T01 e T03 a T07, ou seja, decisões, esqueleto, Eureka, Config, Vault e Gateway.
- **Sábado (05/12):** T08, T09, T11, T12, T13, T14, T15, T16 e T22, ou seja, orchestrator, legado, GraphQL, Lambda, resiliência e observabilidade.
- **Domingo (06/12):** T17, T18, T23, T24 e T25, ou seja, IA, RAG, MCP e Chaos Monkey.
- **Segunda (07/12):** T27, T19, T26, T28, T10, T20 e T21, ou seja, AWS, JMeter, Knee, ensaio, 12 fatores, vídeos e quadro.
- **Se apertar:** os vídeos ficam só para os itens de 1,0 ponto e para o roteiro de caos; o `dpb-ai` roda com uma instância só.

---

## Material que preciso receber

A implementação tem que seguir o que o professor mostrou. Eu peço o material de cada tema quando chegar a tarefa dele. Se houver repositório de exemplo das aulas, ele vale mais que os slides.

- **Discovery Service (Eureka), para a T04:** config de peers, `defaultZone`, self-preservation e o que ele mostra no dashboard.
- **API Gateway, para a T07:** rotas em YAML ou em Java, e quais filtros ele usa.
- **Config Server, para a T05:** estrutura do repo Git e se o refresh é manual ou pelo Spring Cloud Bus.
- **Vault, para a T06:** modo dev ou servidor, KV v1 ou v2, e se o Vault é lido direto pelo Spring Cloud Vault ou via Config Server.
- **HTTP Interface, para a T08:** se usa `RestClient` ou `WebClient`, e se integra com `lb://`.
- **GraphQL, para a T12:** schema-first, `@QueryMapping` e qual cliente ele usa.
- **Serverless / Lambda, para a T22:** se usa Spring Cloud Function, se expõe por Function URL ou API Gateway da AWS, e como o serviço chama a função.
- **Resiliência, para a T14 a T16:** anotações ou código programático, os parâmetros, e a "fórmula" de composição dos padrões.
- **Chaos Monkey, para a T18:** quais ataques ele usa e como liga e desliga.
- **Observabilidade, para a T09 e a T13:** a pilha (Prometheus, Grafana, Zipkin, Jaeger, Tempo, Loki) e o dashboard dos circuit breakers.
- **Spring AI, para a T17 e a T23:** tipo de memória, vector store e advisors.
- **MCP, para a T24 e a T25:** transporte (stdio, SSE ou Streamable HTTP), anotações e qual MCP de terceiro ele usou.
- **12-Factor, para a T10:** o formato de explicação que ele espera.

---

## Conta AWS (verificada em 04/12/2026)

- **Plano:** grátis, ativo até 01/03/2027, com US$ 138,06 de crédito.
- **EC2:**
  - Tipos liberados: t3.micro, t3.small, t4g.micro, t4g.small, t8i.micro, t8i.small, t9g.micro, t9g.small, c7i-flex.large e m7i-flex.large.
  - Cota de 16 vCPUs. O D12 usa 6.
- **Bedrock:**
  - Funciona pela API no plano grátis.
  - `us.amazon.nova-2-lite-v1:0` está ativo e respondeu em 1,2 a 1,5 s, com 150 tokens de saída.
  - `amazon.titan-embed-text-v2:0` gera vetores de 1024 dimensões.
- **Custo das 3 EC2s:**
  - m7i-flex.large custa US$ 0,0958/h e t3.small, US$ 0,0208/h. As três somam cerca de US$ 0,21/h.
  - Ligadas 24 h por 4 dias, dariam cerca de US$ 20.

## Como seguimos

Os slides vêm tarefa a tarefa: antes de cada tema, eu peço o material dele.
