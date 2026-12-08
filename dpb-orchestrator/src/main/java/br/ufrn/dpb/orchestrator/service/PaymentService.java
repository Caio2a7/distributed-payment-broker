package br.ufrn.dpb.orchestrator.service;

import br.ufrn.dpb.orchestrator.client.AiClient;
import br.ufrn.dpb.orchestrator.client.LegacyClient;
import br.ufrn.dpb.orchestrator.client.LegacyClient.LegacyAuthorization;
import br.ufrn.dpb.orchestrator.client.LegacyClient.LegacyAuthorizeRequest;
import br.ufrn.dpb.orchestrator.client.ValidationClient;
import br.ufrn.dpb.orchestrator.client.ValidationClient.ValidationResult;
import br.ufrn.dpb.orchestrator.config.DpbProperties;
import br.ufrn.dpb.orchestrator.dto.PaymentRequest;
import br.ufrn.dpb.orchestrator.dto.PaymentResponse;
import br.ufrn.dpb.orchestrator.dto.RiskAssessment;

import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Duration;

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

    public PaymentResponse process(PaymentRequest r, String idempotencyKey) {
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
            return new PaymentResponse("DENY".equals(risk.decision()) ? "DENIED" : "REVIEW", null, null, risk, risk.reason());
        }
        try {
            LegacyAuthorization a = legacy.authorize(new LegacyAuthorizeRequest(r.mid(), r.operation(), idempotencyKey, v.cardNumber(),
                r.expMonth(), r.expYear(), r.amount(), r.installments()));
            return new PaymentResponse(a.status(), a.fingerprint(), a.liquidAmount(), risk, null);
        } catch (WebClientResponseException e) {
            if (!e.getStatusCode().is4xxClientError()) {
                throw e;
            }
            // 4xx do legado e regra de negocio (ex.: chave reusada com outro pedido), nao falha de infraestrutura
            return new PaymentResponse("REJECTED", null, null, risk, e.getResponseBodyAsString());
        }
    }
}
