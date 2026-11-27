package br.ufrn.dpb.orchestrator.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "dpb")
public class DpbProperties {
    private String legacyUrl = "http://localhost:8080";
    private String validationUrl = "http://localhost:8400/validate";
    private long maxAmount = 5_000_000;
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
