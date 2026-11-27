package br.ufrn.dpb.ai;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Assistente do lojista: memoria por lojista no Postgres (Chat Memory JDBC), politicas por RAG (pgvector)
 * e ferramentas MCP. Como nos slides de memoria: advisor de memoria antes do QuestionAnswerAdvisor,
 * para o historico guardar a pergunta do usuario e nao o prompt aumentado com os documentos, e uma
 * conversa por usuario ("conversation-" + lojista). O PromptChatMemoryAdvisor dos slides saiu do Spring AI 2.0;
 * o MessageChatMemoryAdvisor faz o mesmo com mensagens por papel, que o Nova suporta.
 * O template do QuestionAnswerAdvisor (rag-context.st) troca o padrao "responda so pelo contexto", que fazia
 * o modelo recusar ou inventar saldo e PTAX em vez de chamar as ferramentas.
 */
@Service
public class AssistantService {
    private final ChatClient chatClient;
    private final AiTools tools;
    private final Resource system;

    public AssistantService(ChatClient.Builder builder, ChatMemory chatMemory, VectorStore vectorStore, AiTools tools,
                            @Value("classpath:prompts/assistant-system.st") Resource system,
                            @Value("classpath:prompts/rag-context.st") Resource ragContext) {
        this.chatClient = builder
            .defaultAdvisors(
                MessageChatMemoryAdvisor.builder(chatMemory).build(),
                QuestionAnswerAdvisor.builder(vectorStore).searchRequest(SearchRequest.builder().topK(2).build())
                    .promptTemplate(new PromptTemplate(ragContext)).build(),
                // prompt e resposta no log em DEBUG (logging.level.org.springframework.ai.chat.client.advisor=DEBUG)
                new SimpleLoggerAdvisor())
            .build();
        this.tools = tools;
        this.system = system;
    }

    public String chat(String merchantId, String message) {
        return chatClient.prompt()
            .system(s -> s.text(system).param("mid", merchantId))
            .user(message)
            .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, "conversation-" + merchantId))
            .toolCallbacks(tools.assistant())
            .toolContext(Map.of(GuardedToolCallback.MID, merchantId))
            .call()
            .content()
            // o Nova ignora o "sem markdown" do prompt as vezes; a resposta vai para um cliente de texto puro
            .replace("**", "");
    }
}
