package br.ufrn.dpb.ai;

import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Ferramentas dos servidores MCP (dpb-mcp-server por Streamable HTTP e mcp-server-fetch por stdio),
 * todas embrulhadas no GuardedToolCallback.
 */
@Component
public class AiTools {
    private static final Logger LOGGER = Logger.getLogger(AiTools.class.getName());
    /** O risco so precisa do historico do lojista; buscar na web deixaria a decisao lenta. */
    private static final Set<String> RISK_TOOLS = Set.of("saldo", "extrato");

    private final List<ToolCallback> all;

    public AiTools(SyncMcpToolCallbackProvider mcp, AiProperties properties, JsonMapper json) {
        this.all = Arrays.stream(mcp.getToolCallbacks())
            .<ToolCallback>map(t -> new GuardedToolCallback(t, properties.getFetchAllowedHosts(), json))
            .toList();
        LOGGER.info(() -> "ferramentas MCP: " + all.stream().map(t -> t.getToolDefinition().name()).toList());
    }

    public List<ToolCallback> assistant() {
        return all;
    }

    public List<ToolCallback> risk() {
        return all.stream().filter(t -> RISK_TOOLS.contains(t.getToolDefinition().name())).toList();
    }
}
