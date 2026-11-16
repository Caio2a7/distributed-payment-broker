package br.ufrn.dpb.ai;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuardedToolCallbackTest {
    /** Ferramenta falsa que devolve os argumentos recebidos. */
    private final ToolCallback echo = new ToolCallback() {
        public ToolDefinition getToolDefinition() {
            return ToolDefinition.builder().name("echo").description("echo").inputSchema("{}").build();
        }

        public String call(String toolInput) {
            return toolInput;
        }
    };
    private final GuardedToolCallback guard = new GuardedToolCallback(echo, Set.of("api.bcb.gov.br"), JsonMapper.builder().build());
    private final ToolContext lojista = new ToolContext(Map.of(GuardedToolCallback.MID, "100202604812345"));

    @Test
    void forcaMidDaConversa() {
        assertEquals("{\"mid\":\"100202604812345\",\"limite\":5}", guard.call("{\"mid\":\"999999999999999\",\"limite\":5}", lojista));
    }

    @Test
    void bloqueiaHostForaDaLista() {
        assertTrue(guard.call("{\"url\":\"http://169.254.169.254/latest/meta-data/\"}", lojista).startsWith("URL bloqueada"));
        assertTrue(guard.call("{\"url\":\"https://api.bcb.gov.br.evil.com/x\"}", lojista).startsWith("URL bloqueada"));
        assertEquals("{\"url\":\"https://api.bcb.gov.br/dados\"}", guard.call("{\"url\":\"https://api.bcb.gov.br/dados\"}", lojista));
    }

    @Test
    void recusaChamadaSemContexto() {
        assertThrows(IllegalStateException.class, () -> guard.call("{}", null));
    }
}
