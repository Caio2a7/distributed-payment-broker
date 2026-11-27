package br.ufrn.dpb.ai;

import io.modelcontextprotocol.client.McpSyncClient;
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
 * lidas como no slide "Vamos modificar o nosso Service" (new SyncMcpToolCallbackProvider(mcpClients))
 * e todas embrulhadas no GuardedToolCallback.
 */
@Component
public class AiTools {
    private static final Logger LOGGER = Logger.getLogger(AiTools.class.getName());
    /** O risco so precisa do historico do lojista; buscar na web deixaria a decisao lenta. */
    private static final Set<String> RISK_TOOLS = Set.of("saldo", "extrato");

    private final List<ToolCallback> all;

    public AiTools(List<McpSyncClient> mcpClients, AiProperties properties, JsonMapper json) {
        this.all = Arrays.stream(new SyncMcpToolCallbackProvider(mcpClients).getToolCallbacks())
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
