#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
source 00-config.sh
case "${1:-}" in
  start)
    pgrep -f '[A]pacheJMeter.*dpb-carga[.]jtl' >/dev/null \
      || setsid ./07-jmeter.sh -n -l /tmp/dpb-carga.jtl -j /tmp/dpb-carga-jmeter.log > /dev/null 2>&1 < /dev/null &
    echo "JMeter sem interface no gateway: 8 usuarios, 8 req/s; 30 s com 0% de erro antes do caos"
    sleep 30
    apps 'for p in 8300 8301; do
      curl -sf -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/assaults -H "Content-Type: application/json" \
        -d "{\"level\":1,\"latencyActive\":false,\"exceptionsActive\":true,\"killApplicationActive\":false}"
      curl -sf -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/enable
    done'
    echo "chaos monkey no dpb-ai 8300 e 8301: toda chamada falha"
    authorizers 'sudo systemctl stop dpb-authorizer'
    echo "legado parado (os dois dpb-authorizer)"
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
    sleep 15
    pkill -f '[A]pacheJMeter.*dpb-carga[.]jtl' && echo "JMeter parado depois de 15 s com 0% de erro" || true
    ;;
  *)
    echo "uso: $0 start|stop" >&2
    exit 1
    ;;
esac
