package br.ufrn.dpb.orchestrator.controller;

import br.ufrn.dpb.middleware.protocol.RemotingException;
import br.ufrn.dpb.orchestrator.config.SecurityConfig;
import br.ufrn.dpb.orchestrator.dto.PaymentRequest;
import br.ufrn.dpb.orchestrator.dto.PaymentResponse;
import br.ufrn.dpb.orchestrator.service.PaymentService;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClientException;

import java.util.logging.Logger;
import java.util.regex.Pattern;

@RestController
public class PaymentController {
    private static final Logger LOGGER = Logger.getLogger(PaymentController.class.getName());
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    // o mid vem do token, nunca do corpo: um lojista nao cobra em nome de outro
    @PostMapping("/payments")
    public ResponseEntity<PaymentResponse> pay(@AuthenticationPrincipal Jwt jwt,
                                               @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
                                               @RequestBody PaymentRequest request) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            return ResponseEntity.badRequest().body(new PaymentResponse("INVALID", null, null, null,
                "header Idempotency-Key obrigatorio, de 8 a 64 letras, digitos, '_' ou '-'"));
        }
        PaymentResponse response = paymentService.process(request.forMerchant(jwt.getClaimAsString(SecurityConfig.MID_CLAIM)), idempotencyKey);
        int status = switch (response.status()) {
            case "INVALID" -> 422;
            // sem resposta do ledger: repetir com a mesma chave e seguro
            case "FAILED" -> 503;
            case "PENDING" -> 202;
            default -> 200;
        };
        return ResponseEntity.status(status).body(response);
    }

    @ExceptionHandler({CallNotPermittedException.class, BulkheadFullException.class,
        WebClientException.class, IllegalStateException.class, RemotingException.class})
    public ResponseEntity<PaymentResponse> unavailable(RuntimeException e) {
        LOGGER.warning(() -> "pagamento indisponivel: " + e);
        return ResponseEntity.status(503).body(new PaymentResponse("UNAVAILABLE", null, null, null,
            "servico temporariamente indisponivel"));
    }
}
