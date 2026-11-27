#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
dados 'docker exec dpb-postgres psql -U dpb -d dpb -c "delete from spring_ai_chat_memory"'
apps 'for p in 8100 8101 8300 8301; do curl -s -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/disable; done
for u in dpb-orchestrator1:8100 dpb-orchestrator2:8101 dpb-ai1:8300 dpb-ai2:8301 dpb-mcp-server:8500; do
  echo "${u%%:*}: $(curl -s localhost:${u##*:}/actuator/health | grep -o "\"status\":\"[A-Z]*\"" | head -1)"
done
for p in 8100 8101; do echo "circuit breakers $p: $(curl -s localhost:$p/actuator/circuitbreakers | python3 -c "import json,sys; print(\" \".join(k+\"=\"+v[\"state\"] for k,v in json.load(sys.stdin)[\"circuitBreakers\"].items()))")"; done'
gw 'echo "dpb-api-gateway: $(curl -s localhost:8000/actuator/health | grep -o "\"status\":\"[A-Z]*\"" | head -1)"'
infra 'for u in dpb-eureka1:8761 dpb-eureka2:8762 dpb-config-server:8888; do
  echo "${u%%:*}: $(curl -s localhost:${u##*:}/actuator/health | grep -o "\"status\":\"[A-Z]*\"" | head -1)"
done'
