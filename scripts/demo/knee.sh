#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
rate_limit 10000 20000
trap 'rate_limit 10 20' EXIT
jmeter -t "$ROOT/scripts/demo/jmeter/knee.jmx" "${JMETER_OPTS[@]}" -JHOST="$GATEWAY" -JTOKEN="$(token)" "$@"
