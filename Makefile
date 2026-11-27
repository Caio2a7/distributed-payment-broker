JARS = dpb-gateway/target/dpb-gateway-1.0.0.jar dpb-ledger/target/dpb-ledger-1.0.0.jar dpb-authorizer/target/dpb-authorizer-1.0.0.jar
RUN = .run

SPRING_JARS = dpb-eureka-server/target/dpb-eureka-server-1.0.0.jar dpb-config-server/target/dpb-config-server-1.0.0.jar dpb-api-gateway/target/dpb-api-gateway-1.0.0.jar dpb-orchestrator/target/dpb-orchestrator-1.0.0.jar dpb-ai/target/dpb-ai-1.0.0.jar dpb-mcp-server/target/dpb-mcp-server-1.0.0.jar dpb-validation-function/target/dpb-validation-function-1.0.0-aws.jar

DEV_ENV = $(RUN)/dev.env

-include $(DEV_ENV)
export VAULT_TOKEN DPB_DB_PASSWORD

.PHONY: build run spring infra stop

build:
	mvn -q clean package

$(JARS) $(SPRING_JARS):
	mvn -q package -DskipTests

run: $(JARS) stop
	@mkdir -p $(RUN)
	@java -jar dpb-gateway/target/dpb-gateway-1.0.0.jar > $(RUN)/gateway.log 2>&1 & echo $$! > $(RUN)/gateway.pid
	@sleep 2
	@for m in ledger authorizer; do java -jar dpb-$$m/target/dpb-$$m-1.0.0.jar > $(RUN)/$$m.log 2>&1 & echo $$! > $(RUN)/$$m.pid; done
	@echo "rodando; logs em $(RUN)/*.log"

$(DEV_ENV):
	@mkdir -p $(RUN)
	@printf 'VAULT_TOKEN=%s\nDPB_DB_PASSWORD=%s\n' $$(openssl rand -hex 16) $$(openssl rand -hex 16) > $@

infra: $(DEV_ENV)
	@command -v uvx >/dev/null || { echo "instale o uv (uvx): o dpb-ai sobe o mcp-server-fetch com ele"; exit 1; }
	@grep -qw server1 /etc/hosts || echo '127.0.0.1 server1 server2' | sudo tee -a /etc/hosts >/dev/null
	@docker compose up -d
	@scripts/vault-secrets.sh

spring: $(SPRING_JARS) infra
	@for n in 1 2; do java -jar dpb-eureka-server/target/dpb-eureka-server-1.0.0.jar --spring.profiles.active=server$$n > $(RUN)/eureka$$n.log 2>&1 & echo $$! > $(RUN)/eureka$$n.pid; done
	@java -jar dpb-config-server/target/dpb-config-server-1.0.0.jar > $(RUN)/config.log 2>&1 & echo $$! > $(RUN)/config.pid
	@until curl -sf localhost:8888/actuator/health >/dev/null; do sleep 1; done
	@java -jar dpb-api-gateway/target/dpb-api-gateway-1.0.0.jar > $(RUN)/api-gateway.log 2>&1 & echo $$! > $(RUN)/api-gateway.pid
	@java -jar dpb-validation-function/target/dpb-validation-function-1.0.0-aws.jar > $(RUN)/validation.log 2>&1 & echo $$! > $(RUN)/validation.pid
	@java -jar dpb-mcp-server/target/dpb-mcp-server-1.0.0.jar > $(RUN)/mcp.log 2>&1 & echo $$! > $(RUN)/mcp.pid
	@until curl -sf localhost:8500/actuator/health >/dev/null; do sleep 1; done
	@java -jar dpb-ai/target/dpb-ai-1.0.0.jar > $(RUN)/ai.log 2>&1 & echo $$! > $(RUN)/ai.pid
	@for p in 8100 8101; do PORT=$$p java -jar dpb-orchestrator/target/dpb-orchestrator-1.0.0.jar > $(RUN)/orchestrator-$$p.log 2>&1 & echo $$! > $(RUN)/orchestrator-$$p.pid; done
	@echo "spring rodando; logs em $(RUN)/*.log"

stop:
	@for f in $(RUN)/*.pid; do [ -f $$f ] || continue; p=$$(cat $$f); kill $$p 2>/dev/null; while kill -0 $$p 2>/dev/null; do sleep 0.2; done; rm -f $$f; done
