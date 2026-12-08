#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
TOKEN=$(token)
seq 1 60 | xargs -P 60 -I{} curl -s -o /dev/null -w '%{http_code}\n' -X POST "http://$GATEWAY:8000/payments" \
  -H 'Content-Type: application/json' -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: rate-limit-$$-{}" \
  -d "{\"operation\":\"PAYMENT\",\"cardNumber\":\"4111111111111111\",\"expMonth\":12,\"expYear\":2030,\"amount\":1{}$((RANDOM % 90 + 10)),\"installments\":1}" \
  | sort | uniq -c
