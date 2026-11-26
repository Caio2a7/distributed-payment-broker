package br.ufrn.dpb.ai.service;

import br.ufrn.dpb.ai.config.AiProperties;
import br.ufrn.dpb.ai.dto.RiskAssessment;
import br.ufrn.dpb.ai.dto.RiskInput;
import br.ufrn.dpb.ai.tool.AiTools;
import br.ufrn.dpb.ai.tool.GuardedToolCallback;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

@Service
public class RiskService {
    private static final Logger LOGGER = Logger.getLogger(RiskService.class.getName());
    private static final Set<String> DECISIONS = Set.of("APPROVE", "REVIEW", "DENY");

    private final ChatClient chatClient;
    private final AiProperties properties;
    private final AiTools tools;
    private final Resource userTemplate;

    public RiskService(ChatClient.Builder builder, AiProperties properties, VectorStore vectorStore, AiTools tools,
                       @Value("classpath:prompts/risk-system.st") Resource system,
                       @Value("classpath:prompts/risk-user.st") Resource userTemplate,
                       @Value("classpath:prompts/rag-context.st") Resource ragContext) {
        this.chatClient = builder
            .defaultSystem(system)
            .defaultAdvisors(
                // o risco sempre precisa da formula antifraude, sem o filtro a busca traria estornos ou taxas
                QuestionAnswerAdvisor.builder(vectorStore)
                    .searchRequest(SearchRequest.builder().topK(1).filterExpression("source == 'antifraude.md'").build())
                    .promptTemplate(new PromptTemplate(ragContext)).build(),
                new SimpleLoggerAdvisor())
            .build();
        this.properties = properties;
        this.tools = tools;
        this.userTemplate = userTemplate;
    }

    public RiskAssessment assess(RiskInput in) {
        if (in.amount() <= properties.getLlmThreshold()) {
            return rules(in);
        }
        ResponseEntity<ChatResponse, LlmDecision> r = chatClient.prompt()
            .user(u -> u.text(userTemplate)
                .param("mid", in.mid()).param("operation", in.operation()).param("brand", in.brand())
                .param("amount", in.amount()).param("installments", in.installments()))
            .toolCallbacks(tools.risk())
            .toolContext(Map.of(GuardedToolCallback.MID, in.mid()))
            .call()
            .responseEntity(LlmDecision.class);
        Usage usage = r.response() == null ? null : r.response().getMetadata().getUsage();
        if (usage != null) {
            LOGGER.info(() -> "risco LLM: tokens entrada=" + usage.getPromptTokens() + " saida=" + usage.getCompletionTokens());
        }
        return sanitize(r.entity());
    }

    static RiskAssessment sanitize(LlmDecision d) {
        if (d == null || d.decision() == null || !DECISIONS.contains(d.decision().toUpperCase())) {
            return new RiskAssessment("REVIEW", 50, "resposta da IA fora do formato", "llm");
        }
        int score = Math.clamp(d.score(), 0, 100);
        // a decisao sai do score pelas faixas da politica, o modelo as vezes erra a faixa
        return new RiskAssessment(decision(score), score, d.reason(), "llm");
    }

    static RiskAssessment rules(RiskInput in) {
        int score = 10;
        if (in.installments() > 6) {
            score += 20;
        }
        if ("REFUND".equals(in.operation())) {
            score += 20;
        }
        return new RiskAssessment(decision(score), score, "regra: valor abaixo do limite da IA", "rules");
    }

    static String decision(int score) {
        return score >= 70 ? "DENY" : score >= 40 ? "REVIEW" : "APPROVE";
    }

    record LlmDecision(String decision, int score, String reason) {
    }
}
