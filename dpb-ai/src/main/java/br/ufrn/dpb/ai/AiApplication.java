package br.ufrn.dpb.ai;

import io.modelcontextprotocol.client.transport.customizer.McpSyncHttpClientRequestCustomizer;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AiApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiApplication.class, args);
    }

    @Bean
    ChatMemory chatMemory(ChatMemoryRepository chatMemoryRepository) {
        return MessageWindowChatMemory.builder().chatMemoryRepository(chatMemoryRepository).maxMessages(10).build();
    }

    // o host da URL do MCP e o nome no Eureka; cada requisicao MCP vai para uma instancia escolhida pelo LoadBalancer
    @Bean
    McpSyncHttpClientRequestCustomizer mcpDiscovery(LoadBalancerClient loadBalancer) {
        return (request, method, endpoint, body, context) -> {
            ServiceInstance instance = loadBalancer.choose(endpoint.getHost());
            if (instance == null) {
                throw new IllegalStateException("No instance of " + endpoint.getHost() + " in Eureka");
            }
            request.uri(loadBalancer.reconstructURI(instance, endpoint));
        };
    }
}
