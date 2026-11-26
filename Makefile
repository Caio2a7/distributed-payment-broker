RUN = .run
DEV_ENV = $(RUN)/dev.env
JARS = $(foreach m,eureka-server config-server api-gateway orchestrator ai mcp-server ledger authorizer,dpb-$(m)/target/dpb-$(m)-1.0.0.jar) dpb-validation-function/target/dpb-validation-function-1.0.0-aws.jar

.PHONY: build run stop diagrama

# compila tudo com os testes e deixa a maquina pronta para o make run
build: $(DEV_ENV)
	@command -v uvx >/dev/null || { echo "instale o uv (uvx): o dpb-ai sobe o mcp-server-fetch com ele"; exit 1; }
	@command -v docker >/dev/null || { echo "instale o Docker: a infra local roda no docker compose"; exit 1; }
	@grep -qw server1 /etc/hosts || echo '127.0.0.1 server1 server2' | sudo tee -a /etc/hosts >/dev/null
	mvn -q clean package -Dmaven.test.redirectTestOutputToFile=true
	@echo "build ok; suba com make run"

$(DEV_ENV):
	@mkdir -p $(RUN)
	@printf 'VAULT_TOKEN=%s\nDPB_DB_PASSWORD=%s\n' $$(openssl rand -hex 16) $$(openssl rand -hex 16) > $@

# sobe infra, legado e microsservicos, e mostra o que ficou no ar
run: $(DEV_ENV)
	@ls $(JARS) >/dev/null 2>&1 || $(MAKE) build
	@$(MAKE) -s stop
	@scripts/run-local.sh

stop:
	@for f in $(RUN)/*.pid; do [ -f $$f ] || continue; p=$$(cat $$f); kill $$p 2>/dev/null; while kill -0 $$p 2>/dev/null; do sleep 0.2; done; rm -f $$f; done

diagrama: docs/arquitetura.svg
	chromium --headless=new --disable-gpu --hide-scrollbars --window-size=1200,570 --force-device-scale-factor=1.5 --screenshot=$(CURDIR)/arquitetura.png file://$(CURDIR)/docs/arquitetura.svg
