package br.ufrn.dpb.ai;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * RAG: na subida, grava as politicas de classpath:rag/*.md no pgvector (embeddings Titan V2).
 * Id fixo por arquivo: o pgvector faz upsert, entao duas instancias subindo juntas nao duplicam
 * e um documento editado substitui o antigo. Cada politica e curta: um arquivo, um documento.
 */
@Component
public class PolicyDocuments implements ApplicationRunner {
    private static final Logger LOGGER = Logger.getLogger(PolicyDocuments.class.getName());
    private final VectorStore vectorStore;

    public PolicyDocuments(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        List<Document> docs = new ArrayList<>();
        for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath:rag/*.md")) {
            String name = r.getFilename();
            docs.add(new Document(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)).toString(),
                r.getContentAsString(StandardCharsets.UTF_8), Map.of("source", name)));
        }
        try {
            vectorStore.add(docs);
            LOGGER.info(() -> "RAG: " + docs.size() + " politicas no pgvector");
        } catch (RuntimeException e) {
            // sem Bedrock na subida o servico segue; o assistente so perde o contexto das politicas
            LOGGER.warning(() -> "RAG: falha ao gravar politicas: " + e);
        }
    }
}
