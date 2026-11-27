#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
source 00-config.sh
aws lambda delete-function-concurrency --function-name dpb-validation
echo "lambda dpb-validation liberada"
legado 'sudo systemctl start dpb-gateway; until curl -s -o /dev/null localhost:8080; do sleep 1; done'
echo "legado no ar (dpb-gateway :8080)"
apps 'for p in 8300 8301; do
  curl -sf -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/disable
  curl -sf -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/assaults -H "Content-Type: application/json" \
    -d "{\"level\":5,\"latencyActive\":true,\"exceptionsActive\":true,\"killApplicationActive\":true}"
done'
echo "chaos monkey desligado no dpb-ai"
apps python3 - CLOSED dpbAi legacy validation < espera-cbs.py
