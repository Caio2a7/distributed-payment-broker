package br.ufrn.dpb.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Set;

@ConfigurationProperties(prefix = "dpb.ai")
public class AiProperties {
    private long llmThreshold = 100_000;
    private Set<String> fetchAllowedHosts = Set.of("www.bcb.gov.br", "olinda.bcb.gov.br", "api.bcb.gov.br");

    public long getLlmThreshold() {
        return llmThreshold;
    }

    public void setLlmThreshold(long llmThreshold) {
        this.llmThreshold = llmThreshold;
    }

    public Set<String> getFetchAllowedHosts() {
        return fetchAllowedHosts;
    }

    public void setFetchAllowedHosts(Set<String> fetchAllowedHosts) {
        this.fetchAllowedHosts = fetchAllowedHosts;
    }
}
