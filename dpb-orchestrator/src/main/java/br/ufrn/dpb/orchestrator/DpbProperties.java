package br.ufrn.dpb.orchestrator;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Valores vindos do Config Server; com setters o /actuator/refresh consegue religar o bean. */
@ConfigurationProperties(prefix = "dpb")
public class DpbProperties {
    /** Endereco HTTP do dpb-gateway legado (fora do Eureka). */
    private String legacyUrl = "http://localhost:8080";
    /** URL da dpb-validation-function: Function URL do Lambda na AWS (variavel DPB_VALIDATIONURL). */
    private String validationUrl = "http://localhost:8400/validate";
    /** Maior valor aceito por pagamento, em centavos. */
    private long maxAmount = 5_000_000;
    /** Tempo maximo esperando a analise de risco do dpb-ai antes do fallback. */
    private long riskTimeoutMs = 6_000;

    public String getLegacyUrl() {
        return legacyUrl;
    }

    public void setLegacyUrl(String legacyUrl) {
        this.legacyUrl = legacyUrl;
    }

    public String getValidationUrl() {
        return validationUrl;
    }

    public void setValidationUrl(String validationUrl) {
        this.validationUrl = validationUrl;
    }

    public long getMaxAmount() {
        return maxAmount;
    }

    public void setMaxAmount(long maxAmount) {
        this.maxAmount = maxAmount;
    }

    public long getRiskTimeoutMs() {
        return riskTimeoutMs;
    }

    public void setRiskTimeoutMs(long riskTimeoutMs) {
        this.riskTimeoutMs = riskTimeoutMs;
    }
}
