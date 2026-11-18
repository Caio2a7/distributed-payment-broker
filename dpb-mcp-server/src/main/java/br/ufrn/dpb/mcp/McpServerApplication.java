package br.ufrn.dpb.mcp;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

@SpringBootApplication
public class McpServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(McpServerApplication.class, args);
    }

    /** HTTP Interface do legado; o endereco vem do Config Server (recurso anexado, fator IV). */
    @Bean
    LegacyClient legacyClient(RestClient.Builder builder, @Value("${dpb.legacy-url:http://localhost:8080}") String legacyUrl) {
        RestClient restClient = builder.baseUrl(legacyUrl).build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build().createClient(LegacyClient.class);
    }
}
