package br.ufrn.dpb.orchestrator.assistant;

import br.ufrn.dpb.orchestrator.payment.AiClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Chat do lojista; o id do lojista (MID) vira o id da conversa na memoria do dpb-ai. */
@RestController
public class AssistantController {
    private final AiClient aiClient;

    public AssistantController(AiClient aiClient) {
        this.aiClient = aiClient;
    }

    public record ChatRequest(String message) {
    }

    @PostMapping("/assistant/chat")
    public ResponseEntity<Map<String, String>> chat(@RequestHeader("X-Merchant-Id") String merchantId,
                                                    @RequestBody ChatRequest request) {
        if (!merchantId.matches("\\d{15}") || request.message() == null || request.message().isBlank()
            || request.message().length() > 2000) {
            return ResponseEntity.badRequest().body(Map.of("error", "X-Merchant-Id com 15 digitos e message ate 2000 caracteres"));
        }
        return ResponseEntity.ok(Map.of("answer", aiClient.chat(merchantId, request.message())));
    }
}
