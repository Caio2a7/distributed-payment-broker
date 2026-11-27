package br.ufrn.dpb.ai;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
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
import java.util.UUID;
import java.util.logging.Logger;

/**
 * RAG como nos slides: TikaDocumentReader le cada politica de classpath:rag/*.md, o TokenTextSplitter
 * divide em chunks e o VectorStore (pgvector, embeddings Titan V2) grava. Id fixo por chunk e
 * remocao previa pela origem: duas instancias subindo juntas nao duplicam e um documento editado
 * substitui o antigo.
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
        try {
            int total = 0;
            for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath:rag/*.md")) {
                String name = r.getFilename();
                List<Document> chunks = new TokenTextSplitter().apply(new TikaDocumentReader(r).read());
                List<Document> docs = new ArrayList<>();
                for (int i = 0; i < chunks.size(); i++) {
                    Document c = chunks.get(i);
                    docs.add(Document.builder()
                        .id(UUID.nameUUIDFromBytes((name + "#" + i).getBytes(StandardCharsets.UTF_8)).toString())
                        .text(c.getText()).metadata(c.getMetadata()).metadata("source", name).build());
                }
                vectorStore.delete("source == '" + name + "'");
                vectorStore.add(docs);
                total += docs.size();
            }
            int n = total;
            LOGGER.info(() -> "RAG: " + n + " chunks das politicas no pgvector");
        } catch (RuntimeException e) {
            // sem Bedrock na subida o servico segue; o assistente so perde o contexto das politicas
            LOGGER.warning(() -> "RAG: falha ao gravar politicas: " + e);
        }
    }
}
