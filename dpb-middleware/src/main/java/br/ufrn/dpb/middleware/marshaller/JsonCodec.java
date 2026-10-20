package br.ufrn.dpb.middleware.marshaller;

import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.protocol.RemotingException;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.lang.reflect.Parameter;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/** Codificacao JSON por nome: cada parametro e lido pela chave de seu @Param. */
public final class JsonCodec {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private JsonCodec() {}

    /** Junta o corpo JSON (objeto) com os parametros da query string; o corpo tem prioridade. */
    public static byte[] mergeArgs(byte[] body, String rawQuery) {
        JsonObject args = parseObject(body);
        if (rawQuery != null && !rawQuery.isEmpty()) {
            for (String pair : rawQuery.split("&")) {
                int eq = pair.indexOf('=');
                String key = decodeUrl(eq < 0 ? pair : pair.substring(0, eq));
                String value = eq < 0 ? "" : decodeUrl(pair.substring(eq + 1));
                if (!args.has(key)) {
                    args.addProperty(key, value);
                }
            }
        }
        return args.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static Object[] decodeArgs(byte[] body, Parameter[] params) {
        JsonObject args = parseObject(body);
        Object[] values = new Object[params.length];
        for (int i = 0; i < params.length; i++) {
            String name = params[i].getAnnotation(Param.class).name();
            JsonElement element = args.get(name);
            if (element == null || element.isJsonNull()) {
                throw bad("Missing parameter '" + name + "'");
            }
            try {
                values[i] = GSON.fromJson(element, params[i].getParameterizedType());
            } catch (RuntimeException e) {
                throw bad("Invalid value for parameter '" + name + "'");
            }
            // Gson devolve null para constante de enum desconhecida
            if (values[i] == null) {
                throw bad("Invalid value for parameter '" + name + "'");
            }
        }
        return values;
    }

    public static byte[] encode(Object value) {
        return GSON.toJson(value).getBytes(StandardCharsets.UTF_8);
    }

    private static JsonObject parseObject(byte[] body) {
        if (body == null || body.length == 0) {
            return new JsonObject();
        }
        try {
            JsonElement root = JsonParser.parseString(new String(body, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) {
                throw bad("JSON body must be an object");
            }
            return root.getAsJsonObject();
        } catch (RemotingException e) {
            throw e;
        } catch (RuntimeException e) {
            throw bad("Invalid JSON body");
        }
    }

    private static String decodeUrl(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw bad("Invalid query string");
        }
    }

    private static RemotingException bad(String message) {
        return new RemotingException(RemotingException.Kind.BAD_REQUEST, message);
    }
}
