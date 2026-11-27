#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
case $1 in
  liga) cfg='{"level":1,"latencyActive":false,"exceptionsActive":true,"killApplicationActive":false}'; a=enable; n=16 ;;
  desliga) cfg='{"level":5,"latencyActive":true,"exceptionsActive":true,"killApplicationActive":true}'; a=disable; n=6 ;;
  *) echo "uso: $0 liga|desliga"; exit 1 ;;
esac
apps "for p in 8300 8301; do curl -s -o /dev/null -X POST localhost:\$p/actuator/chaosmonkey/assaults -H 'Content-Type: application/json' -d '$cfg'; curl -s -X POST localhost:\$p/actuator/chaosmonkey/$a; echo; done"
[ "$1" = desliga ] && sleep 11
for i in $(seq 1 $n); do
  curl -s -X POST "http://$INFRA:8000/payments" -H 'Content-Type: application/json' \
    -d "{\"mid\":\"100202607965432\",\"operation\":\"PAYMENT\",\"cardNumber\":\"4111111111111111\",\"expMonth\":12,\"expYear\":2030,\"amount\":$((150000 + RANDOM)),\"installments\":1}" \
    | grep -o '"source":"[a-z]*"'
done
apps 'for p in 8100 8101; do echo "circuit breakers $p: $(curl -s localhost:$p/actuator/circuitbreakers | python3 -c "import json,sys; print(\" \".join(k+\"=\"+v[\"state\"] for k,v in json.load(sys.stdin)[\"circuitBreakers\"].items()))")"; done'
