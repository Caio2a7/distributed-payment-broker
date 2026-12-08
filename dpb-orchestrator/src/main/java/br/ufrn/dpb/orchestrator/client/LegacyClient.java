package br.ufrn.dpb.orchestrator.client;

import br.ufrn.dpb.middleware.broker.LookupClient;
import br.ufrn.dpb.orchestrator.config.DpbProperties;

import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.support.WebClientAdapter;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.List;
import java.util.Map;

// o primeiro trecho do path e o id do objeto remoto: o Lookup diz em que no do legado ele esta
@Component
public class LegacyClient {
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    interface Api {
        @PostExchange("/payments/authorize")
        Mono<LegacyAuthorization> authorize(@RequestBody LegacyAuthorizeRequest request);

        @PostExchange("/accounts/register")
        Mono<AccountView> register(@RequestBody Map<String, String> request);

        @PostExchange("/accounts/staff")
        Mono<AccountView> staff(@RequestBody Map<String, String> request);

        @PostExchange("/accounts/credentials")
        Mono<Credentials> credentials(@RequestBody Map<String, String> request);

        @GetExchange("/accounts/list")
        Mono<List<AccountView>> list(@RequestParam("status") String status);

        @PostExchange("/accounts/approve")
        Mono<AccountView> approve(@RequestBody Map<String, String> request);

        @PostExchange("/accounts/reject")
        Mono<AccountView> reject(@RequestBody Map<String, String> request);

        @GetExchange("/ledger/balance")
        Mono<Long> balance(@RequestHeader("X-Merchant-Id") String mid);

        @GetExchange("/ledger/statement")
        Mono<List<StatementEntry>> statement(@RequestHeader("X-Merchant-Id") String mid, @RequestParam("limit") int limit);
    }

    public record LegacyAuthorizeRequest(String mid, String operation, String idempotencyKey, String cardNumber,
                                         int expMonth, int expYear, long amount, long installments) {
    }

    public record LegacyAuthorization(String fingerprint, String status, long liquidAmount) {
    }

    public record AccountView(String id, String email, String role, String status, String tradingName,
                              String cnpj, String mid, String createdAt, String reason) {
    }

    public record Credentials(String id, String email, String passwordHash, String role, String status, String mid) {
    }

    public record StatementEntry(String at, String type, long amount, long balance) {
    }

    private final Api api;

    public LegacyClient(WebClient.Builder builder, DpbProperties properties) {
        LookupClient lookup = new LookupClient(properties.getLookupUrl());
        WebClient webClient = builder.baseUrl("http://legado")
            .filter((request, next) -> Mono.fromCallable(() -> lookup.direct(request.url()))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(uri -> next.exchange(ClientRequest.from(request).url(uri).build()))
                // no caiu: esquece o endereco para a proxima chamada perguntar ao Lookup, sem esperar o cache vencer
                .doOnError(WebClientRequestException.class, e -> lookup.evict(request.url().getPath().split("/")[1])))
            .build();
        this.api = HttpServiceProxyFactory.builderFor(WebClientAdapter.create(webClient)).build().createClient(Api.class);
    }

    @CircuitBreaker(name = "legacy")
    @Bulkhead(name = "legacy")
    public LegacyAuthorization authorize(LegacyAuthorizeRequest request) {
        return api.authorize(request).block(TIMEOUT);
    }

    @CircuitBreaker(name = "legacy")
    public AccountView register(String email, String passwordHash, String tradingName, String cnpj) {
        return api.register(Map.of("email", email, "passwordHash", passwordHash, "tradingName", tradingName, "cnpj", cnpj)).block(TIMEOUT);
    }

    @CircuitBreaker(name = "legacy")
    public AccountView createStaff(String email, String passwordHash, String role) {
        return api.staff(Map.of("email", email, "passwordHash", passwordHash, "role", role)).block(TIMEOUT);
    }

    @CircuitBreaker(name = "legacy")
    public Credentials credentials(String email) {
        return api.credentials(Map.of("email", email)).block(TIMEOUT);
    }

    @CircuitBreaker(name = "legacy")
    public List<AccountView> list(String status) {
        return api.list(status).block(TIMEOUT);
    }

    @CircuitBreaker(name = "legacy")
    public AccountView approve(String id) {
        return api.approve(Map.of("id", id)).block(TIMEOUT);
    }

    @CircuitBreaker(name = "legacy")
    public AccountView reject(String id, String reason) {
        return api.reject(Map.of("id", id, "reason", reason)).block(TIMEOUT);
    }

    @CircuitBreaker(name = "legacy")
    public long balance(String mid) {
        return api.balance(mid).block(TIMEOUT);
    }

    @CircuitBreaker(name = "legacy")
    public List<StatementEntry> statement(String mid, int limit) {
        return api.statement(mid, limit).block(TIMEOUT);
    }
}
