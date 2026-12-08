ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
INFRA=${INFRA:-$(terraform -chdir="$ROOT/cloud" output -raw infra_public_ip)}
APPS=${APPS:-$(terraform -chdir="$ROOT/cloud" output -raw apps_public_ip)}
GATEWAY=${GATEWAY:-$(terraform -chdir="$ROOT/cloud" output -raw gateway_public_ip)}
POSTGRES=${POSTGRES:-$(terraform -chdir="$ROOT/cloud" output -raw postgres_public_ip)}
LEGADO=${LEGADO:-$(terraform -chdir="$ROOT/cloud" output -raw ledger_public_ip)}
AUTHORIZERS=${AUTHORIZERS:-$(terraform -chdir="$ROOT/cloud" output -json authorizer_public_ips | grep -oE '[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+' | tr '\n' ' ')}
export AWS_DEFAULT_REGION=${AWS_DEFAULT_REGION:-us-east-1}
set -a; . "$ROOT/cloud/secrets.env"; set +a
. "$ROOT/scripts/auth.sh"
token() { dpb_merchant_token "http://$GATEWAY:8000"; }
SSH_OPTS=(-i "$ROOT/cloud/dpb-key.pem" -o StrictHostKeyChecking=no -o LogLevel=ERROR)
JMETER_OPTS=(-Jsave_automatically_before_run=false -JjmeterPlugin.customColorsDispatcher=custompalette -JjmeterPlugin.customColorsDispatcher.options=D62728,2CA02C)
infra() { ssh "${SSH_OPTS[@]}" "ec2-user@$INFRA" "$@"; }
apps() { ssh "${SSH_OPTS[@]}" "ec2-user@$APPS" "$@"; }
gw() { ssh "${SSH_OPTS[@]}" "ec2-user@$GATEWAY" "$@"; }
pg() { ssh "${SSH_OPTS[@]}" "ec2-user@$POSTGRES" "$@"; }
legado() { ssh "${SSH_OPTS[@]}" "ec2-user@$LEGADO" "$@"; }
authorizers() { for ip in $AUTHORIZERS; do ssh "${SSH_OPTS[@]}" "ec2-user@$ip" "$@"; done; }
rate_limit() {
  gw "sed -i 's/^RATE_LIMIT_REPLENISH=.*/RATE_LIMIT_REPLENISH=$1/; s/^RATE_LIMIT_BURST=.*/RATE_LIMIT_BURST=$2/' dpb.env
    sudo systemctl restart dpb-api-gateway
    until curl -sf localhost:8001/actuator/health > /dev/null; do sleep 2; done
    echo 'rate limit do gateway: $1 req/s, burst $2'"
}
