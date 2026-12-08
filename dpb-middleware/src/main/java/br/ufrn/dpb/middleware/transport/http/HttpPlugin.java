package br.ufrn.dpb.middleware.transport.http;

import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.client.PollObject;
import br.ufrn.dpb.middleware.client.Requestor;
import br.ufrn.dpb.middleware.marshaller.JsonCodec;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.RemotingException;
import br.ufrn.dpb.middleware.transport.ServerRequestHandler;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public class HttpPlugin implements ServerRequestHandler {
    private static final Logger LOGGER = Logger.getLogger(HttpPlugin.class.getName());
    private static final int MAX_BODY = 64 * 1024;
    private static final int MAX_HEADERS = 64;
    private static final Pattern HEADER_VALUE = Pattern.compile("[A-Za-z0-9_.-]{1,64}");
    private static final byte[] ACCEPTED = "{\"accepted\":true}".getBytes();
    private static final long POLL_TTL_MS = 60_000;

    private record Poll(PollObject<byte[]> result, long createdAt) {
    }

    private final int port;
    private final Map<String, Poll> polls = new ConcurrentHashMap<>();
    private HttpServer server;
    private Broker broker;
    private Requestor requestor;

    public HttpPlugin(int port) {
        this.port = port;
    }

    @Override
    public void start(Broker broker) throws IOException {
        this.broker = broker;
        this.requestor = broker.requestor();
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::handle);
        server.start();
        LOGGER.info(() -> "HTTP plug-in listening on port " + port);
    }

    private void handle(HttpExchange ex) {
        try {
            String[] parts = ex.getRequestURI().getPath().split("/", 3);
            String objectId = parts.length > 1 ? parts[1] : "";
            String operation = parts.length > 2 ? parts[2] : "";
            if (objectId.equals("_lookup")) {
                send(ex, 200, JsonCodec.encode(operation.isEmpty() ? broker.lookup().references() : broker.lookup().resolve(operation)));
                return;
            }
            if (objectId.equals("_poll")) {
                poll(ex, operation);
                return;
            }
            if (objectId.isEmpty()) {
                throw new RemotingException(RemotingException.Kind.NOT_FOUND, "Use /{objectId}/{operation}");
            }
            if (!broker.objectIds().contains(objectId)) {
                throw new RemotingException(RemotingException.Kind.NOT_FOUND,
                    "Object '" + objectId + "' is not hosted here, find it at /_lookup/" + objectId);
            }
            byte[] body = ex.getRequestBody().readNBytes(MAX_BODY + 1);
            if (body.length > MAX_BODY) {
                throw new RemotingException(RemotingException.Kind.BAD_REQUEST, "Body larger than " + MAX_BODY + " bytes");
            }
            Invocation inv = new Invocation(objectId, operation, Invocation.Encoding.JSON, context(ex),
                JsonCodec.mergeArgs(body, ex.getRequestURI().getRawQuery()));

            String mode = ex.getRequestHeaders().getFirst("X-Invocation-Mode");
            switch (mode == null ? "" : mode.toLowerCase()) {
                case "" -> requestor.invoke(inv, (result, error) -> {
                    if (error != null) {
                        sendError(ex, error);
                    } else {
                        send(ex, result.length == 0 ? 204 : 200, result);
                    }
                });
                case "oneway" -> {
                    requestor.fireAndForget(inv);
                    send(ex, 202, ACCEPTED);
                }
                case "sync" -> {
                    requestor.syncWithServer(inv);
                    send(ex, 202, ACCEPTED);
                }
                case "poll" -> {
                    // poll que ninguem buscou em 60 s sai do mapa, senao ele so cresce
                    long now = System.currentTimeMillis();
                    polls.values().removeIf(p -> now - p.createdAt() > POLL_TTL_MS);
                    String id = UUID.randomUUID().toString();
                    polls.put(id, new Poll(requestor.invokeAsync(inv), now));
                    send(ex, 202, JsonCodec.encode(Map.of("poll", "/_poll/" + id)));
                }
                default -> throw new RemotingException(RemotingException.Kind.BAD_REQUEST, "Unknown X-Invocation-Mode: " + mode);
            }
        } catch (IOException e) {
            sendError(ex, RemotingException.of(e));
        } catch (RuntimeException e) {
            sendError(ex, RemotingException.of(e));
        }
    }

    private void poll(HttpExchange ex, String id) {
        Poll entry = polls.get(id);
        PollObject<byte[]> poll = entry == null ? null : entry.result();
        if (poll == null) {
            sendError(ex, new RemotingException(RemotingException.Kind.NOT_FOUND, "Unknown poll id"));
        } else if (!poll.isResultAvailable()) {
            send(ex, 202, "{\"done\":false}".getBytes());
        } else {
            polls.remove(id);
            try {
                byte[] result = poll.getResult();
                send(ex, result.length == 0 ? 204 : 200, result);
            } catch (RemotingException e) {
                sendError(ex, e);
            }
        }
    }

    private static Map<String, String> context(HttpExchange ex) {
        Map<String, String> context = new HashMap<>();
        if (ex.getRequestHeaders().size() > MAX_HEADERS) {
            throw new RemotingException(RemotingException.Kind.BAD_REQUEST, "More than " + MAX_HEADERS + " headers");
        }
        ex.getRequestHeaders().forEach((name, values) -> {
            String key = Invocation.header(name);
            String value = values.getFirst();
            if (key.getBytes(StandardCharsets.UTF_8).length > 255 || value.getBytes(StandardCharsets.UTF_8).length > 255) {
                throw new RemotingException(RemotingException.Kind.BAD_REQUEST, "Header too long: " + name);
            }
            context.put(key, value);
        });
        context.put(Invocation.HTTP_METHOD, ex.getRequestMethod());
        putHeader(ex, "X-Client-Id", Invocation.CLIENT, context);
        putHeader(ex, "X-Trace-Id", Invocation.TRACE_ID, context);
        return context;
    }

    private static void putHeader(HttpExchange ex, String header, String key, Map<String, String> context) {
        String value = ex.getRequestHeaders().getFirst(header);
        if (value == null) {
            return;
        }
        if (!HEADER_VALUE.matcher(value).matches()) {
            throw new RemotingException(RemotingException.Kind.BAD_REQUEST, "Invalid " + header);
        }
        context.put(key, value);
    }

    private static void sendError(HttpExchange ex, RemotingException e) {
        send(ex, e.kind().httpStatus, JsonCodec.encode(Map.of("error", String.valueOf(e.getMessage()), "kind", e.kind().name())));
    }

    private static void send(HttpExchange ex, int status, byte[] body) {
        try (ex) {
            ex.getResponseHeaders().set("Content-Type", "application/json");
            if (status == 204) {
                ex.sendResponseHeaders(204, -1);
            } else {
                ex.sendResponseHeaders(status, body.length);
                ex.getResponseBody().write(body);
            }
        } catch (IOException e) {
            LOGGER.fine(() -> "HTTP client went away: " + e.getMessage());
        }
    }

    @Override
    public String protocol() {
        return "http";
    }

    @Override
    public int port() {
        return port;
    }

    @Override
    public void stop() {
        server.stop(0);
    }
}
