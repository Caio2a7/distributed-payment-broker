package br.ufrn.dpb.orchestrator.controller;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.logging.Logger;

// erros das rotas de conta e admin, o PaymentController tem os proprios
@RestControllerAdvice
public class ApiErrors {
    private static final Logger LOGGER = Logger.getLogger(ApiErrors.class.getName());

    // login recusado (401) ou cadastro ainda nao aprovado (403), com o motivo no corpo
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> status(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("error", String.valueOf(e.getReason())));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    // 4xx do ledger e regra de negocio (e-mail repetido, cadastro ja decidido): repassa status e corpo
    @ExceptionHandler(WebClientResponseException.class)
    public ResponseEntity<?> legacy(WebClientResponseException e) {
        if (!e.getStatusCode().is4xxClientError()) {
            return unavailable(e);
        }
        return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
    }

    @ExceptionHandler({CallNotPermittedException.class, BulkheadFullException.class, WebClientException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, String>> unavailable(RuntimeException e) {
        LOGGER.warning(() -> "legado indisponivel: " + e);
        return ResponseEntity.status(503).body(Map.of("error", "servico temporariamente indisponivel"));
    }
}
