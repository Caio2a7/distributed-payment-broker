#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
case $1 in liga) a=enable ;; desliga) a=disable ;; *) echo "uso: $0 liga|desliga"; exit 1 ;; esac
apps "for p in 8100 8101; do curl -s -X POST localhost:\$p/actuator/chaosmonkey/$a; echo; done"
