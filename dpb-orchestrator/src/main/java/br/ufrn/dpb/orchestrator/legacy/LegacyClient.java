package br.ufrn.dpb.orchestrator.legacy;

import br.ufrn.dpb.orchestrator.DpbProperties;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.support.WebClientAdapter;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * Cliente do dpb-gateway legado (fora do Eureka): HTTP Interface + Circuit Breaker + Bulkhead.
 * Sem Retry e sem fallback: autorizar e POST nao idempotente, e nao ha resposta substituta para uma autorizacao.
 */
@Component
public class LegacyClient {
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    /** Plug-in HTTP do legado: POST /{objectId}/{operacao}. */
    interface Api {
        @PostExchange("/payments/authorize")
        Mono<LegacyAuthorization> authorize(@RequestBody LegacyAuthorizeRequest request);
    }

    public record LegacyAuthorizeRequest(String mid, String operation, String cardNumber,
                                         int expMonth, int expYear, long amount, long installments) {
    }

    /** status: PENDING, REJECTED, ACCEPTED, COMPLETED ou FAILED (Transaction.Status do legado). */
    public record LegacyAuthorization(String fingerprint, String status, long liquidAmount) {
    }

    private final Api api;

    public LegacyClient(WebClient.Builder builder, DpbProperties properties) {
        WebClient webClient = builder.baseUrl(properties.getLegacyUrl()).build();
        this.api = HttpServiceProxyFactory.builderFor(WebClientAdapter.create(webClient)).build().createClient(Api.class);
    }

    @CircuitBreaker(name = "legacy")
    @Bulkhead(name = "legacy")
    public LegacyAuthorization authorize(LegacyAuthorizeRequest request) {
        return api.authorize(request).block(TIMEOUT);
    }
}
