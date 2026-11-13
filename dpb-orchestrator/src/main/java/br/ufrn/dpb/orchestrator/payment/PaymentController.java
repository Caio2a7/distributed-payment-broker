package br.ufrn.dpb.orchestrator.payment;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClientException;

import java.util.logging.Logger;

@RestController
public class PaymentController {
    private static final Logger LOGGER = Logger.getLogger(PaymentController.class.getName());
    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/payments")
    public ResponseEntity<PaymentResponse> pay(@RequestBody PaymentRequest request) {
        PaymentResponse response = paymentService.process(request);
        return ResponseEntity.status("INVALID".equals(response.status()) ? 422 : 200).body(response);
    }

    /**
     * Lambda ou legado fora: circuito aberto, bulkhead cheio, erro de rede/5xx ou timeout
     * (o block(timeout) lanca IllegalStateException). O cliente pode tentar de novo.
     */
    @ExceptionHandler({CallNotPermittedException.class, BulkheadFullException.class,
        WebClientException.class, IllegalStateException.class})
    public ResponseEntity<PaymentResponse> unavailable(RuntimeException e) {
        LOGGER.warning(() -> "pagamento indisponivel: " + e);
        return ResponseEntity.status(503).body(new PaymentResponse("UNAVAILABLE", null, null, null,
            "servico temporariamente indisponivel"));
    }
}
