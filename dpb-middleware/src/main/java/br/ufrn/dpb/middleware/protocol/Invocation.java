package br.ufrn.dpb.middleware.protocol;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public record Invocation(String objectId, String operation, Encoding encoding, Map<String, String> context, byte[] body) {
    public enum Encoding { BINARY, JSON }

    public static final String TRACE_ID = "traceId";
    public static final String CLIENT = header("X-Client-Id");
    public static final String HTTP_METHOD = "http.method";

    public static String header(String name) {
        return "header." + name.toLowerCase(Locale.ROOT);
    }

    public Invocation {
        context = new ConcurrentHashMap<>(context);
        body = body != null ? body : new byte[0];
    }
}
