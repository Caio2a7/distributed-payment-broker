package br.ufrn.dpb.mcp;

import br.ufrn.dpb.mcp.client.LegacyClient;
import br.ufrn.dpb.mcp.tool.DpbTools;
import br.ufrn.dpb.middleware.broker.LookupClient;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.http.client.support.HttpRequestWrapper;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import java.net.URI;

@SpringBootApplication
public class McpServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(McpServerApplication.class, args);
    }

    @Bean
    ToolCallbackProvider regDpbTools(DpbTools mcpServer) {
        return MethodToolCallbackProvider.builder().toolObjects(mcpServer).build();
    }

    @Bean
    LegacyClient legacyClient(RestClient.Builder builder, @Value("${dpb.lookup-url:http://localhost:8082}") String lookupUrl) {
        // Direct Broker: o host "legado" e trocado pelo endereco do no que o Lookup devolver
        LookupClient lookup = new LookupClient(lookupUrl);
        RestClient restClient = builder.baseUrl("http://legado")
            .requestInterceptor((request, body, execution) -> execution.execute(new HttpRequestWrapper(request) {
                @Override
                public URI getURI() {
                    return lookup.direct(request.getURI());
                }
            }, body))
            .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build().createClient(LegacyClient.class);
    }
}
