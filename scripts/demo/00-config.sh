ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
INFRA=${INFRA:-$(terraform -chdir="$ROOT/cloud" output -raw infra_public_ip)}
APPS=${APPS:-$(terraform -chdir="$ROOT/cloud" output -raw apps_public_ip)}
SSH_OPTS=(-i "$ROOT/cloud/dpb-key.pem" -o StrictHostKeyChecking=no -o LogLevel=ERROR)
infra() { ssh "${SSH_OPTS[@]}" "ec2-user@$INFRA" "$@"; }
apps() { ssh "${SSH_OPTS[@]}" "ec2-user@$APPS" "$@"; }
