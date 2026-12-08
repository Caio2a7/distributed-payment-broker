#!/usr/bin/env bash
set -e

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CLOUD_DIR="$ROOT_DIR/cloud"

echo "[1/5] Maven package"
mvn clean package -DskipTests -q -f "$ROOT_DIR/pom.xml"

echo "[2/5] Terraform apply"
ADMIN_CIDR="${ADMIN_CIDR:-$(curl -s https://checkip.amazonaws.com)/32}"
terraform -chdir="$CLOUD_DIR" init -input=false > /dev/null
terraform -chdir="$CLOUD_DIR" apply -auto-approve -input=false -var "admin_cidr=$ADMIN_CIDR" > /dev/null

echo "[3/5] Coletando IPs"
KEY="$CLOUD_DIR/dpb-key.pem"
chmod 400 "$KEY"
LEDGER_PUB=$(terraform -chdir="$CLOUD_DIR" output -raw ledger_public_ip)
AUTH_IPS=($(terraform -chdir="$CLOUD_DIR" output -json authorizer_public_ips | grep -oE '[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+'))
INFRA_PUB=$(terraform -chdir="$CLOUD_DIR" output -raw infra_public_ip)
APPS_PUB=$(terraform -chdir="$CLOUD_DIR" output -raw apps_public_ip)
GATEWAY_PUB=$(terraform -chdir="$CLOUD_DIR" output -raw gateway_public_ip)
POSTGRES_PUB=$(terraform -chdir="$CLOUD_DIR" output -raw postgres_public_ip)
VALIDATION_URL=$(terraform -chdir="$CLOUD_DIR" output -raw validation_url)
INFRA_PRIV=10.0.1.20

wait_ssh() {
    until ssh -i "$KEY" -o StrictHostKeyChecking=no -o LogLevel=ERROR -o ConnectTimeout=3 -q ec2-user@"$1" "true" 2>/dev/null; do
        sleep 2
    done
}

echo "[4/5] Aguardando SSH"
wait_ssh "$LEDGER_PUB"
for ip in "${AUTH_IPS[@]}"; do wait_ssh "$ip"; done
wait_ssh "$INFRA_PUB"
wait_ssh "$APPS_PUB"
wait_ssh "$GATEWAY_PUB"
wait_ssh "$POSTGRES_PUB"

deploy_jar() {
    local ip=$1 jar=$2 cmd=$3 unit=$4 xmx=${5:-384m}
    scp -i "$KEY" -o StrictHostKeyChecking=no -o LogLevel=ERROR -q "$jar" ec2-user@"$ip":/home/ec2-user/$unit.jar
    ssh -i "$KEY" -o StrictHostKeyChecking=no -o LogLevel=ERROR ec2-user@"$ip" "
        sudo systemctl stop $unit 2>/dev/null || true
        sudo tee /etc/systemd/system/$unit.service > /dev/null << 'SERVICE'
[Unit]
Description=$unit
After=network.target
[Service]
Type=simple
User=ec2-user
WorkingDirectory=/home/ec2-user
EnvironmentFile=-/home/ec2-user/dpb.env
ExecStart=/usr/bin/java -Xms128m -Xmx$xmx -jar /home/ec2-user/$unit.jar $cmd
Restart=always
RestartSec=3
StandardOutput=append:/home/ec2-user/$unit.log
StandardError=append:/home/ec2-user/$unit.log
[Install]
WantedBy=multi-user.target
SERVICE
        sudo systemctl daemon-reload
        sudo systemctl enable $unit > /dev/null 2>&1
        sudo systemctl restart $unit
    "
}

echo "[5/5] Realizando deploy"
SECRETS="$CLOUD_DIR/secrets.env"
if [ ! -f "$SECRETS" ]; then
    (umask 077; for v in VAULT_TOKEN DPB_DB_PASSWORD DPB_HMAC_SECRET DPB_JWT_SECRET DPB_ADMIN_PASSWORD DPB_MERCHANT_PASSWORD; do
        echo "$v=$(openssl rand -hex 24)"
    done > "$SECRETS")
fi
set -a; . "$SECRETS"; set +a
SSH=(ssh -i "$KEY" -o StrictHostKeyChecking=no -o LogLevel=ERROR)

put_env() {
    printf 'VAULT_TOKEN=%s\nVAULT_ADDR=http://%s:8200\nCONFIG_SERVER_URL=http://%s:8888\n%s' \
        "$VAULT_TOKEN" "$INFRA_PRIV" "$INFRA_PRIV" "$2" \
        | "${SSH[@]}" ec2-user@"$1" "umask 077; cat > /home/ec2-user/dpb.env"
}

echo "[postgres] PostgreSQL + pgvector"
put_env "$POSTGRES_PUB" "DPB_DB_PASSWORD=$DPB_DB_PASSWORD
"
"${SSH[@]}" ec2-user@"$POSTGRES_PUB" '
    cloud-init status --wait >/dev/null
    set -a; . /home/ec2-user/dpb.env; set +a
    docker rm -f dpb-postgres >/dev/null 2>&1 || true
    docker run -d --name dpb-postgres --restart unless-stopped -p 5432:5432 \
        -e POSTGRES_DB=dpb -e POSTGRES_USER=dpb -e POSTGRES_PASSWORD="$DPB_DB_PASSWORD" \
        pgvector/pgvector:0.8.7-pg18-trixie >/dev/null
'

echo "[infra] conteineres e segredos"
put_env "$INFRA_PUB" "DPB_DB_PASSWORD=$DPB_DB_PASSWORD
DPB_HMAC_SECRET=$DPB_HMAC_SECRET
DPB_JWT_SECRET=$DPB_JWT_SECRET
DPB_ADMIN_PASSWORD=$DPB_ADMIN_PASSWORD
"
scp -i "$KEY" -o StrictHostKeyChecking=no -o LogLevel=ERROR -q -r "$ROOT_DIR/scripts/vault-secrets.sh" "$ROOT_DIR/observability" ec2-user@"$INFRA_PUB":/home/ec2-user/
"${SSH[@]}" ec2-user@"$INFRA_PUB" '
    cloud-init status --wait >/dev/null
    set -a; . /home/ec2-user/dpb.env; set +a
    O=/home/ec2-user/observability
    docker rm -f dpb-vault dpb-postgres dpb-redis dpb-zipkin dpb-prometheus dpb-grafana >/dev/null 2>&1 || true
    docker run -d --name dpb-vault --restart unless-stopped --cap-add=IPC_LOCK -p 8200:8200 \
        -e VAULT_DEV_ROOT_TOKEN_ID="$VAULT_TOKEN" hashicorp/vault:2.2 >/dev/null
    docker run -d --name dpb-zipkin --restart unless-stopped -p 9411:9411 \
        -e MEM_MAX_SPANS=50000 -e JAVA_OPTS="-Xms512m -Xmx512m -XX:+ExitOnOutOfMemoryError" openzipkin/zipkin:3.5 >/dev/null
    docker run -d --name dpb-prometheus --restart unless-stopped --network host \
        -v $O/prometheus-aws.yml:/etc/prometheus/prometheus.yml:ro \
        prom/prometheus:v3.7.3 --config.file=/etc/prometheus/prometheus.yml --web.listen-address=:9091 >/dev/null
    docker run -d --name dpb-grafana --restart unless-stopped --network host \
        -e GF_AUTH_ANONYMOUS_ENABLED=true -e GF_AUTH_ANONYMOUS_ORG_ROLE=Viewer \
        -e GF_SECURITY_ADMIN_PASSWORD="$(cat /proc/sys/kernel/random/uuid)" \
        -v $O/grafana/provisioning:/etc/grafana/provisioning:ro \
        -v $O/grafana/dashboards:/var/lib/grafana/dashboards:ro grafana/grafana:12.2.1 >/dev/null
    VAULT_ADDR=http://127.0.0.1:8200 bash /home/ec2-user/vault-secrets.sh
'

echo "[infra] Eureka x2 e Config Server"
deploy_jar "$INFRA_PUB" "$ROOT_DIR/dpb-eureka-server/target/dpb-eureka-server-1.0.0.jar" "--spring.profiles.active=server1" "dpb-eureka1"
deploy_jar "$INFRA_PUB" "$ROOT_DIR/dpb-eureka-server/target/dpb-eureka-server-1.0.0.jar" "--spring.profiles.active=server2" "dpb-eureka2"
deploy_jar "$INFRA_PUB" "$ROOT_DIR/dpb-config-server/target/dpb-config-server-1.0.0.jar" "" "dpb-config-server"
"${SSH[@]}" ec2-user@"$INFRA_PUB" "until curl -sf localhost:8888/actuator/health >/dev/null; do sleep 2; done"

echo "[legado] ledger (hospeda o Lookup) e authorizers (config do Config Server, segredo do Vault)"
for ip in "$LEDGER_PUB" "${AUTH_IPS[@]}"; do put_env "$ip" "DPB_PROFILE=aws
"; done
deploy_jar "$LEDGER_PUB" "$ROOT_DIR/dpb-ledger/target/dpb-ledger-1.0.0.jar" "" "dpb-ledger"
sleep 2
for ip in "${AUTH_IPS[@]}"; do
    deploy_jar "$ip" "$ROOT_DIR/dpb-authorizer/target/dpb-authorizer-1.0.0.jar" "" "dpb-authorizer"
done

echo "[gateway] Redis e API Gateway"
put_env "$GATEWAY_PUB" "ZIPKIN_URL=http://$INFRA_PRIV:9411/api/v2/spans
RATE_LIMIT_REPLENISH=${RATE_LIMIT_REPLENISH:-10}
RATE_LIMIT_BURST=${RATE_LIMIT_BURST:-20}
"
"${SSH[@]}" ec2-user@"$GATEWAY_PUB" '
    cloud-init status --wait >/dev/null
    docker rm -f dpb-redis >/dev/null 2>&1 || true
    docker run -d --name dpb-redis --restart unless-stopped -p 127.0.0.1:6379:6379 redis:8.2-alpine >/dev/null
'
deploy_jar "$GATEWAY_PUB" "$ROOT_DIR/dpb-api-gateway/target/dpb-api-gateway-1.0.0.jar" "" "dpb-api-gateway"

echo "[apps] MCP server, orchestrator x2 e dpb-ai x2 (perfil aws do Config Server)"
put_env "$APPS_PUB" "DPB_VALIDATIONURL=$VALIDATION_URL
ZIPKIN_URL=http://$INFRA_PRIV:9411/api/v2/spans
PATH=/home/ec2-user/.local/bin:/usr/local/bin:/usr/bin:/bin
"
"${SSH[@]}" ec2-user@"$APPS_PUB" "cloud-init status --wait >/dev/null; ~/.local/bin/uvx mcp-server-fetch --help >/dev/null"
deploy_jar "$APPS_PUB" "$ROOT_DIR/dpb-mcp-server/target/dpb-mcp-server-1.0.0.jar" "--spring.profiles.active=aws" "dpb-mcp-server" 256m
deploy_jar "$APPS_PUB" "$ROOT_DIR/dpb-orchestrator/target/dpb-orchestrator-1.0.0.jar" "--spring.profiles.active=aws,chaos-monkey --server.port=8100" "dpb-orchestrator1" 512m
deploy_jar "$APPS_PUB" "$ROOT_DIR/dpb-orchestrator/target/dpb-orchestrator-1.0.0.jar" "--spring.profiles.active=aws,chaos-monkey --server.port=8101" "dpb-orchestrator2" 512m
deploy_jar "$APPS_PUB" "$ROOT_DIR/dpb-ai/target/dpb-ai-1.0.0.jar" "--spring.profiles.active=aws,chaos-monkey --server.port=8300" "dpb-ai1" 512m
deploy_jar "$APPS_PUB" "$ROOT_DIR/dpb-ai/target/dpb-ai-1.0.0.jar" "--spring.profiles.active=aws,chaos-monkey --server.port=8301" "dpb-ai2" 512m

echo "Ledger (Lookup): $LEDGER_PUB | API Gateway: http://$GATEWAY_PUB:8000 | Eureka: http://$INFRA_PUB:8761"
echo "Grafana: http://$INFRA_PUB:3000 | Zipkin: http://$INFRA_PUB:9411 | Validacao (Lambda, so com IAM): $VALIDATION_URL"
echo "ADMIN admin@dpb.local e lojista demo loja@dpb.local: senhas em $SECRETS"
