#!/usr/bin/env bash
# Grava os segredos dos servicos no Vault (modo dev guarda em memoria: rodar apos cada subida).
# Uso: VAULT_TOKEN=... DPB_DB_PASSWORD=... [VAULT_ADDR=http://host:8200] scripts/vault-secrets.sh
set -euo pipefail
: "${VAULT_TOKEN:?defina VAULT_TOKEN}"
: "${DPB_DB_PASSWORD:?defina DPB_DB_PASSWORD}"
VAULT_ADDR=${VAULT_ADDR:-http://127.0.0.1:8200}

until curl -sf "$VAULT_ADDR/v1/sys/health" >/dev/null; do sleep 1; done

# KV v2: o caminho da API leva /data/; equivale a "vault kv put secret/dpb-ai ...".
python3 -c 'import json,os;print(json.dumps({"data":{"spring.datasource.username":"dpb","spring.datasource.password":os.environ["DPB_DB_PASSWORD"]}}))' \
  | curl -sf -H "X-Vault-Token: $VAULT_TOKEN" -X POST --data @- "$VAULT_ADDR/v1/secret/data/dpb-ai" >/dev/null
echo "segredos gravados em $VAULT_ADDR secret/dpb-ai"
