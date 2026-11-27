#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
infra 'docker exec dpb-vault sh -c "VAULT_ADDR=http://127.0.0.1:8200 VAULT_TOKEN=\$VAULT_DEV_ROOT_TOKEN_ID vault kv get -format=json secret/dpb-ai"' \
  | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; print('secret/dpb-ai versao', d['metadata']['version'], 'chaves:', list(d['data']))"
apps 'curl -s localhost:8300/actuator/health | python3 -c "import json,sys; print(\"dpb-ai -> Postgres:\", json.load(sys.stdin)[\"components\"][\"db\"][\"status\"])"'
infra 'docker exec dpb-vault printenv VAULT_DEV_ROOT_TOKEN_ID' | tr -d '\n' | wl-copy
echo "token do Vault copiado: cole em http://$INFRA:8200/ui (Method: Token)"
