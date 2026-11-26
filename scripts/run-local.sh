#!/usr/bin/env bash
# sobe o DPB inteiro na maquina e termina com um resumo do que ficou no ar
# a ordem segue as dependencias: quem chama so sobe depois de quem e chamado estar no Eureka
# assim ninguem fica uns 30 s sem enxergar o outro, e o gateway sobe por ultimo
set -uo pipefail
cd "$(dirname "$0")/.."
RUN=.run
set -a
. "$RUN/dev.env"
set +a

ok() { printf '  \033[32mOK\033[0m     %-24s %-31s %s\n' "$1" "$2" "$3"; }
fail() {
  printf '  \033[31mFALHOU\033[0m %-24s %-31s %s\n' "$1" "$2" "$3"
  tail -n 15 "$3" 2>/dev/null | sed 's/^/         /'
  echo "Parando o que subiu: make stop"
  exit 1
}
start() { java -jar "$2" "${@:3}" > "$RUN/$1.log" 2>&1 & echo $! > "$RUN/$1.pid"; }
# espera ate a condicao passar, no maximo $1 segundos
wait_for() {
  local limit=$1
  shift
  for _ in $(seq "$limit"); do
    "$@" && return 0
    sleep 1
  done
  return 1
}
healthy() { curl -sf "localhost:$1/actuator/health" > /dev/null; }
answers() { curl -s -o /dev/null "localhost:$1"; }
in_eureka() { curl -sf "localhost:8761/eureka/apps/$1" > /dev/null; }
up() { # nome, porta, log, condicao
  local name=$1 url=$2 log=$3
  shift 3
  if wait_for 180 "$@"; then ok "$name" "$url" "$log"; else fail "$name" "$url" "$log"; fi
}

grep -qw server1 /etc/hosts || { echo "Falta '127.0.0.1 server1 server2' no /etc/hosts: rode make build"; exit 1; }
busy=$(for p in 8000 8081 8082 8100 8101 8300 8400 8500 8761 8762 8888 9081 9082; do ss -ltn "sport = :$p" | grep -q LISTEN && echo -n "$p "; done)
[ -z "$busy" ] || { echo "Portas ocupadas: $busy(rode make stop; se for o tunel da cloud, scripts/demo/01-tunel.sh fechar)"; exit 1; }

echo "Infra (Docker): Vault, Postgres, Redis, Zipkin, Prometheus e Grafana"
docker compose up -d --quiet-pull > "$RUN/docker.log" 2>&1 || fail "docker compose" "" "$RUN/docker.log"
scripts/vault-secrets.sh > "$RUN/vault.log" 2>&1 || fail "Vault (segredos)" "http://localhost:8200" "$RUN/vault.log"
ok "Vault (segredos)" "http://localhost:8200" "$RUN/vault.log"

echo "Servicos (logs em $RUN/)"
start eureka1 dpb-eureka-server/target/dpb-eureka-server-1.0.0.jar --spring.profiles.active=server1
start eureka2 dpb-eureka-server/target/dpb-eureka-server-1.0.0.jar --spring.profiles.active=server2
up "Eureka 1" "http://localhost:8761" "$RUN/eureka1.log" healthy 8761
up "Eureka 2" "http://localhost:8762" "$RUN/eureka2.log" healthy 8762

start config dpb-config-server/target/dpb-config-server-1.0.0.jar
up "Config Server" "http://localhost:8888" "$RUN/config.log" healthy 8888

start ledger dpb-ledger/target/dpb-ledger-1.0.0.jar
up "Ledger + Lookup" "tcp 9082, http 8082" "$RUN/ledger.log" answers 8082/_lookup
start authorizer dpb-authorizer/target/dpb-authorizer-1.0.0.jar
up "Authorizer" "tcp 9081, http 8081" "$RUN/authorizer.log" curl -sf localhost:8082/_lookup/payments -o /dev/null

start validation dpb-validation-function/target/dpb-validation-function-1.0.0-aws.jar
up "Validacao (Lambda)" "http://localhost:8400" "$RUN/validation.log" answers 8400

start mcp dpb-mcp-server/target/dpb-mcp-server-1.0.0.jar
up "MCP Server" "http://localhost:8500/mcp" "$RUN/mcp.log" in_eureka DPB-MCP-SERVER

start ai dpb-ai/target/dpb-ai-1.0.0.jar
up "dpb-ai" "http://localhost:8300/graphql" "$RUN/ai.log" in_eureka DPB-AI
# a memoria do chat sobrevive entre execucoes no Postgres, e conversa velha faz o modelo copiar resposta antiga
docker compose exec -T postgres psql -U dpb -d dpb -q -c "delete from spring_ai_chat_memory" > "$RUN/memoria.log" 2>&1 \
  || fail "Memoria do chat" "postgres 5432" "$RUN/memoria.log"
ok "Memoria do chat zerada" "postgres 5432" "$RUN/memoria.log"

start orchestrator1 dpb-orchestrator/target/dpb-orchestrator-1.0.0.jar --server.port=8100
start orchestrator2 dpb-orchestrator/target/dpb-orchestrator-1.0.0.jar --server.port=8101
up "Orchestrator 1" "http://localhost:8100" "$RUN/orchestrator1.log" healthy 8100
up "Orchestrator 2" "http://localhost:8101" "$RUN/orchestrator2.log" healthy 8101
wait_for 60 bash -c '[ "$(curl -s -H "Accept: application/json" localhost:8761/eureka/apps/DPB-ORCHESTRATOR | grep -o "\"status\":\"UP\"" | wc -l)" -ge 2 ]'

start api-gateway dpb-api-gateway/target/dpb-api-gateway-1.0.0.jar
up "API Gateway" "http://localhost:8000" "$RUN/api-gateway.log" healthy 8000

# pagamento de ponta a ponta: gateway, orchestrator, validacao, dpb-ai e legado
echo "Teste de ponta a ponta"
smoke() {
  curl -s -m 30 -H 'Content-Type: application/json' localhost:8000/payments \
    -d "{\"mid\":\"100202607965432\",\"operation\":\"PAYMENT\",\"cardNumber\":\"4111111111111111\",\"expMonth\":12,\"expYear\":2030,\"amount\":1$(date +%M%S),\"installments\":1}" > "$RUN/smoke.log"
  grep -q '"status":"COMPLETED"' "$RUN/smoke.log" && grep -q '"source":"rules"' "$RUN/smoke.log"
}
if wait_for 5 smoke; then ok "Pagamento de teste" "POST localhost:8000/payments" "$RUN/smoke.log"; else fail "Pagamento de teste" "POST localhost:8000/payments" "$RUN/smoke.log"; fi

cat <<EOF

DPB local no ar.
  Insomnia: colecao DPB (localhost)
  Grafana http://localhost:3000   Prometheus http://localhost:9091   Zipkin http://localhost:9411
  Parar tudo: make stop
EOF
