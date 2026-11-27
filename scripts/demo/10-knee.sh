#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
rate_limit() {
  infra "sed -i 's/^RATE_LIMIT_REPLENISH=.*/RATE_LIMIT_REPLENISH=$1/; s/^RATE_LIMIT_BURST=.*/RATE_LIMIT_BURST=$2/' dpb.env
    sudo systemctl restart dpb-api-gateway
    until [ \"\$(curl -s -o /dev/null -w '%{http_code}' localhost:8000/payments)\" = 405 ]; do sleep 2; done
    echo 'rate limit do gateway: $1 req/s, burst $2'"
}
rate_limit 10000 20000
trap 'rate_limit 10 20' EXIT
out="$ROOT/knee.jtl"
rm -f "$out"
jmeter -t "$ROOT/scripts/demo/jmeter/knee.jmx" -JHOST="$INFRA" -JOUT="$out" "$@"
python3 "$ROOT/scripts/demo/10-knee.py" "$out"
