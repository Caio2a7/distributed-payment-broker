package br.ufrn.dpb.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Set;

/** Vem do Config Server; com setter o /actuator/refresh religa o valor. */
@ConfigurationProperties(prefix = "dpb.ai")
public class AiProperties {
    /** Acima deste valor (centavos) a IA decide; abaixo, so a regra. */
    private long llmThreshold = 100_000;
    /** Hosts que o mcp-server-fetch pode consultar (Banco Central: cotacoes e taxas publicas). */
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
