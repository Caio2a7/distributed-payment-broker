# Os 12 fatores no DPB

| Fator | O que é | O que fiz |
|---|---|---|
| I. Codebase | Um repositório por aplicação, de onde saem todos os deploys. | Um repositório Git, um módulo Maven por serviço, cada um com o próprio jar. |
| II. Dependências | Toda dependência declarada e isolada, nada assumido do sistema. | Tudo no `pom.xml`, com versões fixadas por BOM; o jar já leva as dependências. |
| III. Config | Configuração fora do código, vinda do ambiente. | Config Server (Git) para valores, Vault para segredos (senha do Postgres e chave HMAC), variáveis de ambiente só para achar os dois. |
| IV. Serviços de apoio | Banco, cache e outros serviços são recursos anexados por URL, trocáveis sem mudar código. | Postgres, Redis, Zipkin, Bedrock, Lambda, legado e MCP entram por URL; trocar local por AWS é só o perfil `aws`. |
| V. Build, release, run | Etapas separadas: compilar, juntar com a config, executar. | `mvn package` gera o jar, o deploy junta jar e `dpb.env`, o systemd executa. |
| VI. Processos | Processos sem estado; o estado fica num serviço de apoio. | Memória do chat no Postgres, rate limit no Redis, MCP `stateless`: qualquer instância atende qualquer pedido. |
| VII. Port binding | O serviço sobe o próprio servidor e se expõe por uma porta. | Cada serviço tem servidor embutido (Tomcat, Netty no gateway) na porta `PORT`. |
| VIII. Concorrência | Escalar criando mais processos, não processos maiores. | 2 orchestrators e 2 dpb-ai no Eureka, balanceados pelo `lb://` do gateway; virtual threads dentro de cada um. |
| IX. Descartabilidade | Subir rápido e desligar de forma graciosa. | Sobem em segundos, desligam saindo do Eureka antes; o Chaos Monkey mata processos e o systemd repõe. |
| X. Paridade dev/prod | Desenvolvimento e produção o mais parecidos possível. | As mesmas imagens e versões no `docker-compose.yml` local e nas EC2; muda só o perfil. |
| XI. Logs | Log como fluxo de eventos no stdout; quem guarda é o ambiente. | Stdout com traceId e spanId em cada linha; o systemd grava em arquivo e o tracing vai para o Zipkin. |
| XII. Processos de administração | Tarefas pontuais rodam fora do serviço, contra o mesmo ambiente. | `scripts/vault-secrets.sh` grava os segredos; a ingestão do RAG roda na subida, mas é idempotente. |
