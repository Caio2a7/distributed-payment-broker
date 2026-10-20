package br.ufrn.dpb.middleware.protocol;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Invocacao neutra: e o que todo Protocol Plug-In produz e o que o Invoker consome.
 * O corpo (args ou resultado) fica no encoding de origem: BINARY posicional
 * (decodificado pela assinatura do metodo) ou JSON nomeado (decodificado por @Param).
 * O context e o Invocation Context: viaja junto pela rede e os interceptors podem altera-lo.
 */
public record Invocation(String objectId, String operation, Encoding encoding, Map<String, String> context, byte[] body) {
    public enum Encoding { BINARY, JSON }

    public static final String TRACE_ID = "traceId";
    public static final String CLIENT = "client";
    public static final String HTTP_METHOD = "http.method";

    public Invocation {
        context = new ConcurrentHashMap<>(context);
        body = body != null ? body : new byte[0];
    }
}
