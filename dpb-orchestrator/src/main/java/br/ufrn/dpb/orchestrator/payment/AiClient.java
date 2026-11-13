package br.ufrn.dpb.orchestrator.payment;

import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction;
import org.springframework.graphql.client.HttpGraphQlClient;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Cliente GraphQL do dpb-ai; "dpb-ai" e o nome no Eureka, resolvido pelo LoadBalancer.
 * Ordem do Resilience4j: Retry(CircuitBreaker(RateLimiter(Bulkhead(chamada)))). O fallback fica so no Retry,
 * o mais externo: se ficasse no CircuitBreaker, ele engoliria a falha e o Retry nunca repetiria.
 */
@Component
public class AiClient {
    private static final Logger LOGGER = Logger.getLogger(AiClient.class.getName());
    private static final String QUERY = """
        query ($input: RiskInput!) {
          riskAssessment(input: $input) { decision score reason source }
        }
        """;
    private static final String CHAT = """
        mutation ($merchantId: String!, $message: String!) {
          chat(merchantId: $merchantId, message: $message)
        }
        """;

    private final HttpGraphQlClient graphQl;

    public AiClient(WebClient.Builder builder, ReactorLoadBalancerExchangeFilterFunction loadBalancer) {
        this.graphQl = HttpGraphQlClient.builder(builder.filter(loadBalancer).baseUrl("http://dpb-ai/graphql").build()).build();
    }

    @Retry(name = "dpbAi", fallbackMethod = "localRisk")
    @CircuitBreaker(name = "dpbAi")
    @RateLimiter(name = "dpbAi")
    @Bulkhead(name = "dpbAi")
    public RiskAssessment assess(PaymentRequest r, String brand, Duration timeout) {
        Map<String, Object> input = Map.of("mid", r.mid(), "operation", r.operation(), "brand", brand,
            "amount", r.amount(), "installments", r.installments());
        return graphQl.document(QUERY)
            .variable("input", input)
            .retrieve("riskAssessment")
            .toEntity(RiskAssessment.class)
            .block(timeout);
    }

    /** Fallback: circuito aberto, limite de taxa, bulkhead cheio, timeout ou erro; a regra local decide. */
    public RiskAssessment localRisk(PaymentRequest r, String brand, Duration timeout, Throwable e) {
        LOGGER.warning(() -> "dpb-ai indisponivel, usando regra local: " + e);
        return LocalRiskRules.assess(r);
    }

    @CircuitBreaker(name = "dpbAi", fallbackMethod = "chatUnavailable")
    public String chat(String merchantId, String message) {
        return graphQl.document(CHAT)
            .variable("merchantId", merchantId)
            .variable("message", message)
            .retrieve("chat")
            .toEntity(String.class)
            // conversa pode chamar ferramentas MCP (inclusive busca na web): prazo maior que o do risco
            .block(Duration.ofSeconds(30));
    }

    public String chatUnavailable(String merchantId, String message, Throwable e) {
        LOGGER.warning(() -> "chat indisponivel: " + e);
        return "O assistente esta indisponivel no momento. Tente novamente em instantes.";
    }
}
