package br.ufrn.dpb.orchestrator.client;

import br.ufrn.dpb.orchestrator.config.DpbProperties;
import br.ufrn.dpb.orchestrator.dto.PaymentRequest;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.support.WebClientAdapter;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Duration;
import java.util.Map;

@Component
public class ValidationClient {
    // cold start do Lambda com Spring passa de 3 s
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    interface Api {
        @PostExchange(contentType = "application/json")
        Mono<ValidationResult> validate(@RequestBody byte[] body, @RequestHeader Map<String, String> headers);
    }

    public record ValidationResult(boolean valid, String reason, String cardNumber, String brand) {
    }

    private final Api api;
    private final JsonMapper json;
    private final URI url;
    // local a validacao roda sem IAM, na AWS a URL do Lambda so aceita chamada assinada
    private final LambdaSigner signer;

    public ValidationClient(WebClient.Builder builder, DpbProperties properties, JsonMapper json) {
        WebClient webClient = builder.baseUrl(properties.getValidationUrl()).build();
        this.api = HttpServiceProxyFactory.builderFor(WebClientAdapter.create(webClient)).build().createClient(Api.class);
        this.json = json;
        this.url = URI.create(properties.getValidationUrl());
        this.signer = properties.isValidationIam() ? new LambdaSigner(DefaultCredentialsProvider.builder().build(), properties.getAwsRegion()) : null;
    }

    @Retry(name = "validation")
    @CircuitBreaker(name = "validation")
    public ValidationResult validate(PaymentRequest request) {
        byte[] body = json.writeValueAsBytes(request);
        return api.validate(body, signer == null ? Map.of() : signer.headers(url, body)).block(TIMEOUT);
    }
}
