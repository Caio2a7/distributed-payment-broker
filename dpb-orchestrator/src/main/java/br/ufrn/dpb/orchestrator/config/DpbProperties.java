package br.ufrn.dpb.orchestrator.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "dpb")
public class DpbProperties {
    private String lookupUrl = "http://localhost:8082";
    private String validationUrl = "http://localhost:8400/validate";
    private long maxAmount = 5_000_000;
    private long riskTimeoutMs = 6_000;
    private boolean validationIam = false;
    private String awsRegion = "us-east-1";

    public String getLookupUrl() {
        return lookupUrl;
    }

    public void setLookupUrl(String lookupUrl) {
        this.lookupUrl = lookupUrl;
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

    public boolean isValidationIam() {
        return validationIam;
    }

    public void setValidationIam(boolean validationIam) {
        this.validationIam = validationIam;
    }

    public String getAwsRegion() {
        return awsRegion;
    }

    public void setAwsRegion(String awsRegion) {
        this.awsRegion = awsRegion;
    }
}
