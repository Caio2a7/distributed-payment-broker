#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
apps 'pid=$(systemctl show -p MainPID --value dpb-orchestrator2); sudo kill -9 $pid; echo "orchestrator2 (pid $pid) derrubado"
until curl -sf localhost:8101/actuator/health >/dev/null; do sleep 3; done
echo "orchestrator2 de volta (pid $(systemctl show -p MainPID --value dpb-orchestrator2)), reinicios: $(systemctl show -p NRestarts --value dpb-orchestrator2)"'
