package br.ufrn.dpb.orchestrator.controller;

import br.ufrn.dpb.orchestrator.client.AiClient;
import br.ufrn.dpb.orchestrator.config.SecurityConfig;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class AssistantController {
    private final AiClient aiClient;

    public AssistantController(AiClient aiClient) {
        this.aiClient = aiClient;
    }

    public record ChatRequest(String message) {
    }

    @PostMapping("/assistant/chat")
    public ResponseEntity<Map<String, String>> chat(@AuthenticationPrincipal Jwt jwt, @RequestBody ChatRequest request) {
        if (request.message() == null || request.message().isBlank() || request.message().length() > 2000) {
            return ResponseEntity.badRequest().body(Map.of("error", "message de 1 a 2000 caracteres"));
        }
        // a memoria e as ferramentas do assistente ficam presas ao mid do token
        return ResponseEntity.ok(Map.of("answer", aiClient.chat(jwt.getClaimAsString(SecurityConfig.MID_CLAIM), request.message())));
    }
}
