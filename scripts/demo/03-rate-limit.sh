#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
seq 1 60 | xargs -P 60 -I{} curl -s -o /dev/null -w '%{http_code}\n' -X POST "http://$GATEWAY:8000/payments" \
  -H 'Content-Type: application/json' \
  -d "{\"mid\":\"100202607965432\",\"operation\":\"PAYMENT\",\"cardNumber\":\"4111111111111111\",\"expMonth\":12,\"expYear\":2030,\"amount\":1{}$((RANDOM % 90 + 10)),\"installments\":1}" \
  | sort | uniq -c
