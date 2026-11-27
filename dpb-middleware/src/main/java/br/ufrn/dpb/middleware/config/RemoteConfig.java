package br.ufrn.dpb.middleware.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

// cliente do Spring Cloud Config Server e do Vault (KV v2) para os nos sem Spring; falha no boot se faltar algo
public final class RemoteConfig {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private final String app;
    private final Map<String, String> properties;

    private RemoteConfig(String app, Map<String, String> properties) {
        this.app = app;
        this.properties = properties;
    }

    public static RemoteConfig load(String app) {
        String url = env("CONFIG_SERVER_URL", "http://localhost:8888") + "/" + app + "/" + env("DPB_PROFILE", "default");
        Map<String, String> properties = new HashMap<>();
        // propertySources vem do perfil mais especifico ao mais geral: a primeira ocorrencia vence
        for (JsonElement source : get(url, Map.of()).getAsJsonArray("propertySources")) {
            source.getAsJsonObject().getAsJsonObject("source").entrySet()
                .forEach(e -> properties.putIfAbsent(e.getKey(), e.getValue().getAsString()));
        }
        return new RemoteConfig(app, properties);
    }

    public String get(String key) {
        String value = properties.get(key);
        if (value == null) {
            throw new IllegalStateException(key + " ausente no Config Server para " + app);
        }
        return value;
    }

    public int getInt(String key) {
        return Integer.parseInt(get(key));
    }

    public String secret(String key) {
        String token = System.getenv("VAULT_TOKEN");
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("VAULT_TOKEN nao definido");
        }
        String url = env("VAULT_ADDR", "http://127.0.0.1:8200") + "/v1/secret/data/" + app;
        JsonElement value = get(url, Map.of("X-Vault-Token", token)).getAsJsonObject("data").getAsJsonObject("data").get(key);
        if (value == null) {
            throw new IllegalStateException(key + " ausente no Vault em secret/" + app);
        }
        return value.getAsString();
    }

    private static JsonObject get(String url, Map<String, String> headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10));
        headers.forEach(request::header);
        try {
            HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("GET " + url + " -> HTTP " + response.statusCode());
            }
            return JsonParser.parseString(response.body()).getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException("GET " + url + " falhou", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("GET " + url + " interrompido", e);
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
