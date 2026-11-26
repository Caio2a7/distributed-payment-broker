#!/usr/bin/env bash
# uso: tunnel.sh start abre o tunel em segundo plano, tunnel.sh stop derruba
source "$(dirname "$0")/00-config.sh"
case "${1:-}" in
  stop)
    systemctl --user stop dpb-tunel 2>/dev/null
    echo "tunel fechado"
    exit
    ;;
  start) ;;
  *)
    echo "uso: $0 start|stop" >&2
    exit 1
    ;;
esac
if ! systemctl --user is-active -q dpb-tunel; then
  # com o DPB local no ar as portas sao dele, e o health da 8300 enganaria o teste abaixo
  busy=$(for p in 8100 8101 8300 8301 8500; do ss -ltn "sport = :$p" | grep -q LISTEN && echo -n "$p "; done)
  if [ -n "$busy" ]; then
    echo "portas ocupadas: $busy(o DPB local esta rodando? rode make stop)" >&2
    exit 1
  fi
  systemctl --user reset-failed dpb-tunel 2>/dev/null
  systemd-run --user -q --unit dpb-tunel -p Restart=on-failure -p RestartSec=3 \
    ssh "${SSH_OPTS[@]}" -N -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 \
    -L 8100:localhost:8100 -L 8101:localhost:8101 -L 8300:localhost:8300 \
    -L 8301:localhost:8301 -L 8500:localhost:8500 "ec2-user@$APPS"
fi
for _ in $(seq 20); do
  if curl -s -o /dev/null localhost:8300/actuator/health; then
    echo "tunel aberto para $APPS (localhost 8100, 8101, 8300, 8301, 8500); fechar: $0 stop"
    exit
  fi
  sleep 1
done
echo "tunel nao respondeu; veja journalctl --user -u dpb-tunel" >&2
exit 1
