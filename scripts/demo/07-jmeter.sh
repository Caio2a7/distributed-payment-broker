#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
jmeter -t "$ROOT/scripts/dpb-u3-load-test.jmx" -JHOST="$INFRA" -JTHREADS=6 -JDURATION="${1:-600}" -JRPM=480
