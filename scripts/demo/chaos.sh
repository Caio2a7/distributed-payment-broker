#!/usr/bin/env bash
# uso: chaos.sh start derruba dpb-ai, legado e lambda ate os 6 CBs abrirem, chaos.sh stop desfaz ate fecharem
set -euo pipefail
cd "$(dirname "$0")"
source 00-config.sh
case "${1:-}" in
  start)
    apps 'for p in 8300 8301; do
      curl -sf -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/assaults -H "Content-Type: application/json" \
        -d "{\"level\":1,\"latencyActive\":false,\"exceptionsActive\":true,\"killApplicationActive\":false}"
      curl -sf -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/enable
    done'
    echo "chaos monkey no dpb-ai 8300 e 8301: toda chamada falha"
    authorizers 'sudo systemctl stop dpb-authorizer'
    echo "legado parado (os dois dpb-authorizer)"
    # validation por ultimo: aberta, ela corta as chamadas ao dpbAi e ao legacy e eles nao fecham mais
    apps python3 - OPEN dpbAi legacy < espera-cbs.py >/dev/null
    echo "dpbAi e legacy ABERTOS"
    aws lambda put-function-concurrency --function-name dpb-validation --reserved-concurrent-executions 0 >/dev/null
    echo "lambda dpb-validation sem concorrencia: 429"
    apps python3 - OPEN dpbAi legacy validation < espera-cbs.py
    ;;
  stop)
    aws lambda delete-function-concurrency --function-name dpb-validation
    echo "lambda dpb-validation liberada"
    authorizers 'sudo systemctl start dpb-authorizer'
    legado 'until [ "$(curl -s localhost:8082/_lookup/payments | grep -o host | wc -l)" -ge 2 ]; do sleep 1; done'
    echo "legado no ar (os dois dpb-authorizer de volta no Lookup)"
    apps 'for p in 8300 8301; do
      curl -sf -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/disable
      curl -sf -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/assaults -H "Content-Type: application/json" \
        -d "{\"level\":5,\"latencyActive\":true,\"exceptionsActive\":true,\"killApplicationActive\":true}"
    done'
    echo "chaos monkey desligado no dpb-ai"
    apps python3 - CLOSED dpbAi legacy validation < espera-cbs.py
    ;;
  *)
    echo "uso: $0 start|stop" >&2
    exit 1
    ;;
esac
