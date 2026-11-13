package br.ufrn.dpb.orchestrator.payment;

import br.ufrn.dpb.orchestrator.DpbProperties;
import br.ufrn.dpb.orchestrator.legacy.LegacyClient;
import br.ufrn.dpb.orchestrator.legacy.LegacyClient.LegacyAuthorization;
import br.ufrn.dpb.orchestrator.legacy.LegacyClient.LegacyAuthorizeRequest;
import br.ufrn.dpb.orchestrator.validation.ValidationClient;
import br.ufrn.dpb.orchestrator.validation.ValidationClient.ValidationResult;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Duration;

/** Orquestra: limite de valor, validacao (Lambda), risco (dpb-ai) e so entao autorizacao no legado. */
@Service
public class PaymentService {
    private final ValidationClient validation;
    private final AiClient aiClient;
    private final LegacyClient legacy;
    private final DpbProperties properties;

    public PaymentService(ValidationClient validation, AiClient aiClient, LegacyClient legacy, DpbProperties properties) {
        this.validation = validation;
        this.aiClient = aiClient;
        this.legacy = legacy;
        this.properties = properties;
    }

    /**
     * Falhas de infraestrutura da Lambda ou do legado (circuito aberto, bulkhead cheio, timeout, 5xx)
     * sobem como excecao e o PaymentController responde 503. O risco nunca falha: tem fallback local.
     */
    public PaymentResponse process(PaymentRequest r) {
        // limite de negocio, alteravel ao vivo pelo Config Server (/actuator/refresh)
        if (r.amount() > properties.getMaxAmount()) {
            return new PaymentResponse("INVALID", null, null, null,
                "valor acima do limite de " + properties.getMaxAmount() + " centavos");
        }
        ValidationResult v = validation.validate(r);
        if (!v.valid()) {
            return new PaymentResponse("INVALID", null, null, null, v.reason());
        }
        RiskAssessment risk = aiClient.assess(r, v.brand(), Duration.ofMillis(properties.getRiskTimeoutMs()));
        if (!"APPROVE".equals(risk.decision())) {
            // REVIEW fica retido para analise manual; DENY e recusado. Nenhum dos dois chega ao legado.
            return new PaymentResponse("DENY".equals(risk.decision()) ? "DENIED" : "REVIEW", null, null, risk, risk.reason());
        }
        try {
            LegacyAuthorization a = legacy.authorize(new LegacyAuthorizeRequest(r.mid(), r.operation(), v.cardNumber(),
                r.expMonth(), r.expYear(), r.amount(), r.installments()));
            return new PaymentResponse(a.status(), a.fingerprint(), a.liquidAmount(), risk, null);
        } catch (WebClientResponseException e) {
            if (!e.getStatusCode().is4xxClientError()) {
                throw e;
            }
            // 4xx do legado e regra de negocio (ex.: pagamento duplicado), nao falha de infraestrutura
            return new PaymentResponse("REJECTED", null, null, risk, e.getResponseBodyAsString());
        }
    }
}
