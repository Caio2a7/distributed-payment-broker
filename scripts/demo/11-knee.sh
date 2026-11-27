#!/usr/bin/env bash
set -euo pipefail
host=$1; shift
steps=${*:-8 10 12 14 16 18}
dir=$(dirname "$0")
mkdir -p knee
for n in $steps; do
  sleep 15
  jmeter -n -t "$dir/../dpb-u3-load-test.jmx" -JHOST="$host" -JTHREADS="$n" -JDURATION=60 -JRPM=1000000 \
    -l "knee/step-$n.jtl" > "knee/step-$n.log" 2>&1
  echo "degrau $n ok"
done
