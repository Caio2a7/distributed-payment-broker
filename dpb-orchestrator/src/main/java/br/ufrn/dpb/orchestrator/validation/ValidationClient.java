package br.ufrn.dpb.orchestrator.validation;

import br.ufrn.dpb.orchestrator.DpbProperties;
import br.ufrn.dpb.orchestrator.payment.PaymentRequest;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.support.WebClientAdapter;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * Cliente da dpb-validation-function (AWS Lambda, Function URL; local, porta 8400).
 * Validar nao tem efeito colateral, entao pode repetir (Retry cobre o cold start).
 */
@Component
public class ValidationClient {
    // cold start do Lambda com Spring passa de 3 s
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    interface Api {
        @PostExchange
        Mono<ValidationResult> validate(@RequestBody PaymentRequest request);
    }

    /** cardNumber vem normalizado (so digitos). */
    public record ValidationResult(boolean valid, String reason, String cardNumber, String brand) {
    }

    private final Api api;

    public ValidationClient(WebClient.Builder builder, DpbProperties properties) {
        WebClient webClient = builder.baseUrl(properties.getValidationUrl()).build();
        this.api = HttpServiceProxyFactory.builderFor(WebClientAdapter.create(webClient)).build().createClient(Api.class);
    }

    @Retry(name = "validation")
    @CircuitBreaker(name = "validation")
    public ValidationResult validate(PaymentRequest request) {
        return api.validate(request).block(TIMEOUT);
    }
}
