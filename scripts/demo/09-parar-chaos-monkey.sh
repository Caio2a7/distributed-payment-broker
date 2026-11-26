#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
source 00-config.sh
aws lambda delete-function-concurrency --function-name dpb-validation
echo "lambda dpb-validation liberada"
authorizers 'sudo systemctl start dpb-authorizer'
legado 'until [ "$(curl -s localhost:8080/_lookup/payments | grep -o host | wc -l)" -ge 2 ]; do sleep 1; done'
echo "legado no ar (os dois dpb-authorizer de volta no Lookup)"
apps 'for p in 8300 8301; do
  curl -sf -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/disable
  curl -sf -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/assaults -H "Content-Type: application/json" \
    -d "{\"level\":5,\"latencyActive\":true,\"exceptionsActive\":true,\"killApplicationActive\":true}"
done'
echo "chaos monkey desligado no dpb-ai"
apps python3 - CLOSED dpbAi legacy validation < espera-cbs.py
