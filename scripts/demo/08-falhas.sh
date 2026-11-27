#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
apps 'for p in 8100 8101; do echo "orchestrator $p: $(curl -s -X POST localhost:$p/actuator/chaosmonkey/enable)"; done
for p in 8300 8301; do
  curl -s -o /dev/null -X POST localhost:$p/actuator/chaosmonkey/assaults -H "Content-Type: application/json" \
    -d "{\"level\":1,\"latencyActive\":false,\"exceptionsActive\":true,\"killApplicationActive\":false}"
  echo "dpb-ai $p: $(curl -s -X POST localhost:$p/actuator/chaosmonkey/enable)"
done
sudo systemctl stop dpb-orchestrator2 dpb-ai2
echo "instancias paradas: dpb-orchestrator2 (8101) e dpb-ai2 (8301)"'
