#!/usr/bin/env bash
source "$(dirname "$0")/00-config.sh"
echo "tunel aberto para $APPS (Ctrl+C fecha)"
ssh "${SSH_OPTS[@]}" -N -L 8100:localhost:8100 -L 8101:localhost:8101 -L 8300:localhost:8300 \
  -L 8301:localhost:8301 -L 8500:localhost:8500 "ec2-user@$APPS"
