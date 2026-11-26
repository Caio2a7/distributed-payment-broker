package br.ufrn.dpb.orchestrator.client;

import br.ufrn.dpb.middleware.broker.LookupClient;
import br.ufrn.dpb.orchestrator.config.DpbProperties;

import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.support.WebClientAdapter;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;

// sem Retry e sem fallback: autorizar e POST nao idempotente
@Component
public class LegacyClient {
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    interface Api {
        @PostExchange("/payments/authorize")
        Mono<LegacyAuthorization> authorize(@RequestBody LegacyAuthorizeRequest request);
    }

    public record LegacyAuthorizeRequest(String mid, String operation, String cardNumber,
                                         int expMonth, int expYear, long amount, long installments) {
    }

    public record LegacyAuthorization(String fingerprint, String status, long liquidAmount) {
    }

    private final Api api;

    public LegacyClient(WebClient.Builder builder, DpbProperties properties) {
        // Direct Broker: o host "legado" e trocado pelo endereco do authorizer que o Lookup devolver
        LookupClient lookup = new LookupClient(properties.getLookupUrl());
        WebClient webClient = builder.baseUrl("http://legado")
            .filter((request, next) -> Mono.fromCallable(() -> lookup.direct(request.url()))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(uri -> next.exchange(ClientRequest.from(request).url(uri).build())))
            .build();
        this.api = HttpServiceProxyFactory.builderFor(WebClientAdapter.create(webClient)).build().createClient(Api.class);
    }

    @CircuitBreaker(name = "legacy")
    @Bulkhead(name = "legacy")
    public LegacyAuthorization authorize(LegacyAuthorizeRequest request) {
        return api.authorize(request).block(TIMEOUT);
    }
}
