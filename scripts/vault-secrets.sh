#!/usr/bin/env bash
set -euo pipefail
: "${VAULT_TOKEN:?defina VAULT_TOKEN}"
: "${DPB_DB_PASSWORD:?defina DPB_DB_PASSWORD}"
: "${DPB_HMAC_SECRET:?defina DPB_HMAC_SECRET}"
: "${DPB_JWT_SECRET:?defina DPB_JWT_SECRET}"
: "${DPB_ADMIN_PASSWORD:?defina DPB_ADMIN_PASSWORD}"
VAULT_ADDR=${VAULT_ADDR:-http://127.0.0.1:8200}

until curl -sf "$VAULT_ADDR/v1/sys/health" >/dev/null; do sleep 1; done

put() {
  python3 -c 'import json,sys,os;print(json.dumps({"data":{k:os.environ[v] for k,v in (a.split("=") for a in sys.argv[1:])}}))' "${@:2}" \
    | curl -sf -H "X-Vault-Token: $VAULT_TOKEN" -X POST --data @- "$VAULT_ADDR/v1/secret/data/$1" >/dev/null
}
export DPB_DB_USER=dpb
put dpb-ai spring.datasource.username=DPB_DB_USER spring.datasource.password=DPB_DB_PASSWORD
put dpb-authorizer dpb.hmac-secret=DPB_HMAC_SECRET
put dpb-orchestrator dpb.jwt-secret=DPB_JWT_SECRET dpb.admin-password=DPB_ADMIN_PASSWORD
put dpb-api-gateway dpb.jwt-secret=DPB_JWT_SECRET
echo "segredos gravados em $VAULT_ADDR: secret/dpb-ai, dpb-authorizer, dpb-orchestrator, dpb-api-gateway"
