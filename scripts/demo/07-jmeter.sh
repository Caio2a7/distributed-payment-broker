#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
jmeter -t "$ROOT/scripts/demo/jmeter/carga.jmx" -JHOST="$INFRA" "$@"
