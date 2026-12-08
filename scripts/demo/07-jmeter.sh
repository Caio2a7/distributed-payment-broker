#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
jmeter -t "$ROOT/scripts/demo/jmeter/carga.jmx" "${JMETER_OPTS[@]}" -JHOST="$GATEWAY" -JTOKEN="$(token)" "$@"
