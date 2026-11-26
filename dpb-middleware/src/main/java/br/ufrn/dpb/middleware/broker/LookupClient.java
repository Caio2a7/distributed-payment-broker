package br.ufrn.dpb.middleware.broker;

import br.ufrn.dpb.middleware.marshaller.JsonCodec;
import br.ufrn.dpb.middleware.protocol.RemotingException;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

// lado cliente do Lookup: pergunta onde o objeto esta, guarda por alguns segundos e alterna entre os nos (round robin)
public class LookupClient {
    private static final Logger LOGGER = Logger.getLogger(LookupClient.class.getName());
    private static final long CACHE_MS = 3_000;
    private static final Type REFERENCES = TypeToken.getParameterized(List.class, ObjectReference.class).getType();

    private record Entry(List<ObjectReference> refs, long expiresAt) {}

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final String url;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
    private final AtomicInteger next = new AtomicInteger();

    public LookupClient(String url) {
        this.url = url;
    }

    public ObjectReference resolve(String objectId) {
        long now = System.currentTimeMillis();
        Entry entry = cache.get(objectId);
        if (entry == null || entry.expiresAt() <= now) {
            entry = new Entry(fetch(objectId, entry), now + CACHE_MS);
            cache.put(objectId, entry);
        }
        List<ObjectReference> refs = entry.refs();
        if (refs.isEmpty()) {
            throw new RemotingException(RemotingException.Kind.UNAVAILABLE, "No node hosts object '" + objectId + "'");
        }
        return refs.get(Math.floorMod(next.getAndIncrement(), refs.size()));
    }

    // no caiu: esquece o endereco e pergunta de novo na proxima chamada
    public void evict(String objectId) {
        cache.remove(objectId);
    }

    // troca o host da URL pelo do no que hospeda o objeto, o primeiro trecho do path
    public URI direct(URI uri) {
        String[] parts = uri.getRawPath().split("/");
        if (parts.length < 2 || parts[1].isEmpty()) {
            throw new RemotingException(RemotingException.Kind.BAD_REQUEST, "Use /{objectId}/{operation}");
        }
        ObjectReference ref = resolve(parts[1]);
        String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
        return URI.create("http://" + ref.host() + ":" + ref.port("http") + uri.getRawPath() + query);
    }

    private List<ObjectReference> fetch(String objectId, Entry stale) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url + "/_lookup/" + URLEncoder.encode(objectId, StandardCharsets.UTF_8)))
            .timeout(Duration.ofSeconds(2)).build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode());
            }
            return JsonCodec.decode(response.body(), REFERENCES);
        } catch (IOException e) {
            return staleOrFail(objectId, stale, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return staleOrFail(objectId, stale, "interrupted");
        }
    }

    // Lookup fora do ar: segue com os enderecos que ja conhecia
    private static List<ObjectReference> staleOrFail(String objectId, Entry stale, String reason) {
        if (stale != null && !stale.refs().isEmpty()) {
            LOGGER.warning(() -> "Lookup unreachable (" + reason + "), keeping known nodes of '" + objectId + "'");
            return stale.refs();
        }
        throw new RemotingException(RemotingException.Kind.UNAVAILABLE, "Lookup unreachable: " + reason);
    }
}
