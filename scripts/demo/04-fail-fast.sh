#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
apps 'CONFIG_SERVER_URL=http://10.0.1.20:1 PORT=8199 timeout 120 java -jar dpb-orchestrator1.jar > /tmp/fail-fast.log 2>&1
echo "codigo de saida: $?"; grep -m1 -o "Could not locate PropertySource[^;]*" /tmp/fail-fast.log'
