package br.ufrn.dpb.ai;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.util.Set;

/**
 * Os argumentos de ferramenta vem do LLM, que pode ser induzido pelo texto do usuario (prompt injection).
 * - Ferramentas com "mid": o mid e sempre o do lojista da conversa (ToolContext), nunca o que o LLM escreveu.
 * - Ferramenta com "url" (mcp-server-fetch): so hosts da lista; bloqueia, por exemplo, o IMDS da EC2 (SSRF).
 */
public record GuardedToolCallback(ToolCallback delegate, Set<String> allowedHosts, JsonMapper json) implements ToolCallback {
    public static final String MID = "mid";

    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    @Override
    public String call(String toolInput) {
        throw new IllegalStateException("ferramenta chamada sem o contexto do lojista");
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        Object mid = toolContext == null ? null : toolContext.getContext().get(MID);
        if (mid == null) {
            return call(toolInput);
        }
        ObjectNode args = (ObjectNode) json.readTree(toolInput);
        if (args.has(MID)) {
            args.put(MID, mid.toString());
        }
        if (args.has("url")) {
            String host = URI.create(args.get("url").asString()).getHost();
            if (host == null || !allowedHosts.contains(host.toLowerCase())) {
                return "URL bloqueada: so e permitido consultar " + allowedHosts;
            }
        }
        return delegate.call(json.writeValueAsString(args));
    }
}
