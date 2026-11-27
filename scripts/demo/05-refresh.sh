#!/usr/bin/env bash
set -e
source "$(dirname "$0")/00-config.sh"
valor=${1:?uso: $0 <centavos>}
cd "$ROOT"
sed -i "s/^dpb.max-amount=.*/dpb.max-amount=$valor/" dpb-config-repo/dpb-orchestrator.properties
GIT_AUTHOR_DATE="2026-11-26T23:59:59 -0300" GIT_COMMITTER_DATE="2026-11-26T23:59:59 -0300" \
  git commit -q -m "chore(config): dpb.max-amount=$valor" -- dpb-config-repo/dpb-orchestrator.properties
git push -q origin main
apps 'for p in 8100 8101; do echo "refresh $p: $(curl -s -X POST localhost:$p/actuator/refresh)"; done'
