JARS = dpb-broker/target/dpb-broker-1.0.0.jar dpb-ledger/target/dpb-ledger-1.0.0.jar dpb-authorizer/target/dpb-authorizer-1.0.0.jar
RUN = .run

SPRING_JARS = dpb-eureka-server/target/dpb-eureka-server-1.0.0.jar dpb-config-server/target/dpb-config-server-1.0.0.jar dpb-api-gateway/target/dpb-api-gateway-1.0.0.jar dpb-orchestrator/target/dpb-orchestrator-1.0.0.jar dpb-ai/target/dpb-ai-1.0.0.jar dpb-mcp-server/target/dpb-mcp-server-1.0.0.jar dpb-validation-function/target/dpb-validation-function-1.0.0-aws.jar

DEV_ENV = $(RUN)/dev.env

-include $(DEV_ENV)
export VAULT_TOKEN DPB_DB_PASSWORD

.PHONY: build run spring infra stop eureka config api-gateway validation mcp ai orchestrator diagrama

build:
	mvn -q clean package

$(JARS) $(SPRING_JARS):
	mvn -q package -DskipTests

run: $(JARS)
	@curl -sf localhost:8888/actuator/health >/dev/null || { echo "Config Server fora do ar: rode make config (sobe Vault e Config Server)"; exit 1; }
	@for m in broker ledger authorizer; do f=$(RUN)/$$m.pid; [ -f $$f ] || continue; p=$$(cat $$f); kill $$p 2>/dev/null; while kill -0 $$p 2>/dev/null; do sleep 0.2; done; rm -f $$f; done
	@java -jar dpb-broker/target/dpb-broker-1.0.0.jar > $(RUN)/broker.log 2>&1 & echo $$! > $(RUN)/broker.pid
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

start = java -jar $(1) $(3) > $(RUN)/$(2).log 2>&1 & echo $$! > $(RUN)/$(2).pid
healthy = until curl -sf localhost:$(1)/actuator/health >/dev/null; do sleep 1; done

eureka: $(SPRING_JARS) infra
	@$(call start,dpb-eureka-server/target/dpb-eureka-server-1.0.0.jar,eureka1,--spring.profiles.active=server1)
	@$(call start,dpb-eureka-server/target/dpb-eureka-server-1.0.0.jar,eureka2,--spring.profiles.active=server2)

config: eureka
	@$(call start,dpb-config-server/target/dpb-config-server-1.0.0.jar,config)
	@$(call healthy,8888)

api-gateway: config
	@$(call start,dpb-api-gateway/target/dpb-api-gateway-1.0.0.jar,api-gateway)

validation: $(SPRING_JARS)
	@$(call start,dpb-validation-function/target/dpb-validation-function-1.0.0-aws.jar,validation)

mcp: config
	@$(call start,dpb-mcp-server/target/dpb-mcp-server-1.0.0.jar,mcp)
	@$(call healthy,8500)
	@until curl -sf localhost:8761/eureka/apps/DPB-MCP-SERVER >/dev/null || curl -sf localhost:8762/eureka/apps/DPB-MCP-SERVER >/dev/null; do sleep 1; done

ai: mcp
	@$(call start,dpb-ai/target/dpb-ai-1.0.0.jar,ai)

orchestrator: config validation
	@$(call start,dpb-orchestrator/target/dpb-orchestrator-1.0.0.jar,orchestrator1,--server.port=8100)
	@$(call start,dpb-orchestrator/target/dpb-orchestrator-1.0.0.jar,orchestrator2,--server.port=8101)

spring: api-gateway ai orchestrator
	@echo "spring rodando; logs em $(RUN)/*.log"

stop:
	@for f in $(RUN)/*.pid; do [ -f $$f ] || continue; p=$$(cat $$f); kill $$p 2>/dev/null; while kill -0 $$p 2>/dev/null; do sleep 0.2; done; rm -f $$f; done

diagrama: docs/arquitetura.svg
	chromium --headless=new --disable-gpu --hide-scrollbars --window-size=1200,570 --force-device-scale-factor=1.5 --screenshot=$(CURDIR)/arquitetura.png file://$(CURDIR)/docs/arquitetura.svg
