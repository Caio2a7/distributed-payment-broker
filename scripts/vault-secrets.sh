#!/usr/bin/env bash
set -euo pipefail
: "${VAULT_TOKEN:?defina VAULT_TOKEN}"
: "${DPB_DB_PASSWORD:?defina DPB_DB_PASSWORD}"
VAULT_ADDR=${VAULT_ADDR:-http://127.0.0.1:8200}

until curl -sf "$VAULT_ADDR/v1/sys/health" >/dev/null; do sleep 1; done

python3 -c 'import json,os;print(json.dumps({"data":{"spring.datasource.username":"dpb","spring.datasource.password":os.environ["DPB_DB_PASSWORD"]}}))' \
  | curl -sf -H "X-Vault-Token: $VAULT_TOKEN" -X POST --data @- "$VAULT_ADDR/v1/secret/data/dpb-ai" >/dev/null
echo "segredos gravados em $VAULT_ADDR secret/dpb-ai"
