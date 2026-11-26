#!/usr/bin/env bash
# uso: 01-tunel.sh abre o tunel em segundo plano, 01-tunel.sh fechar derruba
source "$(dirname "$0")/00-config.sh"
if [ "${1:-}" = fechar ]; then
  systemctl --user stop dpb-tunel 2>/dev/null
  echo "tunel fechado"
  exit
fi
if ! systemctl --user is-active -q dpb-tunel; then
  systemctl --user reset-failed dpb-tunel 2>/dev/null
  systemd-run --user -q --unit dpb-tunel -p Restart=on-failure -p RestartSec=3 \
    ssh "${SSH_OPTS[@]}" -N -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 \
    -L 8100:localhost:8100 -L 8101:localhost:8101 -L 8300:localhost:8300 \
    -L 8301:localhost:8301 -L 8500:localhost:8500 "ec2-user@$APPS"
fi
for _ in $(seq 20); do
  if curl -s -o /dev/null localhost:8300/actuator/health; then
    echo "tunel aberto para $APPS (localhost 8100, 8101, 8300, 8301, 8500); fechar: $0 fechar"
    exit
  fi
  sleep 1
done
echo "tunel nao respondeu; veja journalctl --user -u dpb-tunel" >&2
exit 1
