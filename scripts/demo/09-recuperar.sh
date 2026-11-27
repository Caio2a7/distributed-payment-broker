#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
apps 'for p in 8100 8300; do echo "$p: $(curl -s -X POST localhost:$p/actuator/chaosmonkey/disable)"; done
curl -s -o /dev/null -X POST localhost:8300/actuator/chaosmonkey/assaults -H "Content-Type: application/json" \
  -d "{\"level\":5,\"latencyActive\":true,\"exceptionsActive\":true,\"killApplicationActive\":true}"
sudo systemctl start dpb-orchestrator2 dpb-ai2
echo "religando dpb-orchestrator2 e dpb-ai2..."
until curl -sf localhost:8101/actuator/health >/dev/null && curl -sf localhost:8301/actuator/health >/dev/null; do sleep 3; done
echo "dpb-orchestrator2 e dpb-ai2 UP"
sleep 15
for p in 8100 8101; do echo "circuit breakers $p: $(curl -s localhost:$p/actuator/circuitbreakers | python3 -c "import json,sys; print(\" \".join(k+\"=\"+v[\"state\"] for k,v in json.load(sys.stdin)[\"circuitBreakers\"].items()))")"; done'
