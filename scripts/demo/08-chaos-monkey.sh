#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
source 00-config.sh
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
