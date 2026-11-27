#!/usr/bin/env bash
# Carga em degraus para Knee e Usable Capacity: ./scripts/knee.sh <ip da infra> [usuarios...]
# Antes, suba o rate limit do gateway (RATE_LIMIT_REPLENISH=2000 RATE_LIMIT_BURST=4000 no dpb.env da infra),
# senao os 429 viram erro; depois restaure 10/20. Analise: python3 scripts/knee.py knee/step-*.jtl
set -euo pipefail
host=$1; shift
steps=${*:-8 10 12 14 16 18}
dir=$(dirname "$0")
mkdir -p knee
for n in $steps; do
  sleep 15  # o circuit breaker volta a fechar (waitDurationInOpenState 10s) antes do proximo degrau
  jmeter -n -t "$dir/dpb-u3-load-test.jmx" -JHOST="$host" -JTHREADS="$n" -JDURATION=60 -JRPM=1000000 \
    -l "knee/step-$n.jtl" > "knee/step-$n.log" 2>&1
  echo "degrau $n ok"
done
