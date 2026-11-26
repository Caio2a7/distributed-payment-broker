package br.ufrn.dpb.middleware;

import br.ufrn.dpb.middleware.annotation.ClientDependent;
import br.ufrn.dpb.middleware.annotation.Header;
import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.OneWay;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.PerRequest;
import br.ufrn.dpb.middleware.annotation.Pooled;
import br.ufrn.dpb.middleware.annotation.RemoteObject;
import br.ufrn.dpb.middleware.annotation.Static;
import br.ufrn.dpb.middleware.annotation.SyncWithServer;
import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.broker.LookupClient;
import br.ufrn.dpb.middleware.broker.ObjectReference;
import br.ufrn.dpb.middleware.client.PollObject;
import br.ufrn.dpb.middleware.client.ResultCallback;
import br.ufrn.dpb.middleware.marshaller.BinaryCodec;
import br.ufrn.dpb.middleware.marshaller.Marshaller;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.RemotingException;
import br.ufrn.dpb.middleware.transport.http.HttpPlugin;
import br.ufrn.dpb.middleware.transport.tcp.TcpPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.Serializable;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class MiddlewareTest {
    public enum Color { RED, BLUE }

    public record Item(String name, Color color, long qty, List<String> tags) {}

    static final AtomicInteger CREATED = new AtomicInteger();

    @RemoteObject(id = "calc")
    public interface CalcClient {
        @MethodMapping(path = "soma")
        int soma(@Param(name = "a") int a, @Param(name = "b") int b);

        @MethodMapping(path = "echo")
        Item echo(@Param(name = "item") Item item);

        @MethodMapping(path = "scale")
        long scale(@Header(name = "X-Factor") long factor, @Param(name = "a") int a);

        @MethodMapping(path = "soma")
        PollObject<Integer> somaLater(@Param(name = "a") int a, @Param(name = "b") int b);

        @MethodMapping(path = "soma")
        void somaCallback(@Param(name = "a") int a, @Param(name = "b") int b, ResultCallback<Integer> callback);

        @MethodMapping(path = "fail")
        void failCallback(ResultCallback<Void> callback);

        @SyncWithServer
        @MethodMapping(path = "soma")
        void somaAck(@Param(name = "a") int a, @Param(name = "b") int b);

        @SyncWithServer
        @MethodMapping(path = "soma")
        int somaAckWithResult(@Param(name = "a") int a, @Param(name = "b") int b);
    }

    @RemoteObject(id = "ghost")
    public interface GhostClient {
        @SyncWithServer
        @MethodMapping(path = "x")
        void ack();

        @OneWay
        @MethodMapping(path = "x")
        void lost();
    }

    @RemoteObject(id = "cart")
    public interface CartClient {
        @OneWay
        @MethodMapping(path = "add")
        void add(@Header(name = "X-Client-Id") String client, @Param(name = "item") String item);

        @OneWay
        @MethodMapping(path = "add")
        int addWithResult(@Param(name = "item") String item);
    }

    @RemoteObject(id = "calc")
    @PerRequest
    public static class Calc {
        public Calc() {
            CREATED.incrementAndGet();
        }

        @MethodMapping(method = MethodMapping.HttpMethod.GET, path = "soma")
        public int soma(@Param(name = "a") int a, @Param(name = "b") int b) {
            return a + b;
        }

        @MethodMapping(path = "echo")
        public Item echo(@Param(name = "item") Item item) {
            return item;
        }

        @MethodMapping(path = "scale")
        public long scale(@Header(name = "X-Factor") long factor, @Param(name = "a") int a) {
            return factor * a;
        }

        @MethodMapping(path = "fail")
        public void fail() {
            throw new IllegalArgumentException("regra violada");
        }
    }

    @RemoteObject(id = "cart")
    @ClientDependent(leaseMillis = 100)
    public static class Cart implements Serializable {
        private final ArrayList<String> items = new ArrayList<>();

        @MethodMapping(path = "add")
        public synchronized int add(@Param(name = "item") String item) {
            items.add(item);
            return items.size();
        }
    }

    @RemoteObject(id = "pool")
    @Pooled(size = 1)
    public static class Pool {
        public Pool() {
            CREATED.incrementAndGet();
        }

        @MethodMapping(path = "ping")
        public String ping() {
            return "pong";
        }
    }

    @RemoteObject(id = "conflict")
    @Static
    @PerRequest
    public static class Conflict {}

    @TempDir
    Path dir;
    Broker broker;

    @AfterEach
    void close() {
        if (broker != null) {
            broker.close();
        }
    }

    private static Invocation json(String obj, String op, Map<String, String> ctx, String body) {
        return new Invocation(obj, op, Invocation.Encoding.JSON, ctx, body.getBytes(StandardCharsets.UTF_8));
    }

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    @Test
    void binaryCodecRoundTrip() {
        Item item = new Item("cafe", Color.BLUE, 3L, List.of("a", "b"));
        Type[] types = {String.class, int.class, Item.class};
        Object[] values = {"x", 42, item};
        assertArrayEquals(values, BinaryCodec.decode(BinaryCodec.encode(values, types), types));
    }

    @Test
    void invocationAndErrorEnvelopeRoundTrip() {
        Invocation inv = new Invocation("payments", "authorize", Invocation.Encoding.BINARY, Map.of("client", "c1"), new byte[]{1, 2});
        Invocation back = Marshaller.decodeInvocation(Marshaller.encodeInvocation(inv));
        assertEquals("payments", back.objectId());
        assertEquals("authorize", back.operation());
        assertEquals("c1", back.context().get("client"));
        assertArrayEquals(new byte[]{1, 2}, back.body());

        RemotingException e = Marshaller.decodeError(Marshaller.encodeError(new RemotingException(RemotingException.Kind.APPLICATION, "x")));
        assertEquals(RemotingException.Kind.APPLICATION, e.kind());
        assertEquals("x", e.getMessage());
    }

    @Test
    void jsonInvocationPerRequestAndErrors() {
        broker = new Broker(dir);
        broker.register(Calc.class, Calc::new);
        var requestor = broker.requestor();
        int before = CREATED.get();

        assertEquals("5", text(requestor.invoke(json("calc", "soma", Map.of(Invocation.HTTP_METHOD, "GET"), "{\"a\":2,\"b\":3}"))));
        assertEquals("7", text(requestor.invoke(json("calc", "soma", Map.of(), "{\"a\":3,\"b\":4}"))));
        assertEquals(2, CREATED.get() - before, "PER_REQUEST cria uma instancia por invocacao");

        assertEquals(RemotingException.Kind.BAD_REQUEST, assertThrows(RemotingException.class,
            () -> requestor.invoke(json("calc", "soma", Map.of(Invocation.HTTP_METHOD, "POST"), "{\"a\":1,\"b\":1}"))).kind());
        assertEquals(RemotingException.Kind.BAD_REQUEST, assertThrows(RemotingException.class,
            () -> requestor.invoke(json("calc", "soma", Map.of(), "{\"a\":1}"))).kind());
        assertEquals(RemotingException.Kind.NOT_FOUND, assertThrows(RemotingException.class,
            () -> requestor.invoke(json("calc", "nope", Map.of(), "{}"))).kind());
        RemotingException app = assertThrows(RemotingException.class, () -> requestor.invoke(json("calc", "fail", Map.of(), "{}")));
        assertEquals(RemotingException.Kind.APPLICATION, app.kind());
        assertEquals("regra violada", app.getMessage());
        assertEquals(RemotingException.Kind.UNAVAILABLE, assertThrows(RemotingException.class,
            () -> requestor.invoke(json("ghost", "x", Map.of(), "{}"))).kind());
    }

    @Test
    void clientProxyUsesBinaryEncoding() {
        broker = new Broker(dir);
        broker.register(Calc.class, Calc::new);
        CalcClient calc = broker.requestor().proxy(CalcClient.class);
        assertEquals(9, calc.soma(4, 5));
        Item item = new Item("pao", Color.RED, 10L, List.of());
        assertEquals(item, calc.echo(item));
    }

    @Test
    void asynchronousModes() throws Exception {
        broker = new Broker(dir);
        broker.register(Calc.class, Calc::new);
        var requestor = broker.requestor();

        PollObject<byte[]> poll = requestor.invokeAsync(json("calc", "soma", Map.of(), "{\"a\":1,\"b\":1}"));
        assertEquals("2", text(poll.getResult()));
        assertTrue(poll.isResultAvailable());

        CompletableFuture<String> callback = new CompletableFuture<>();
        requestor.invoke(json("calc", "fail", Map.of(), "{}"), (r, e) -> callback.complete(e.kind().name()));
        assertEquals("APPLICATION", callback.get(2, TimeUnit.SECONDS));

        requestor.syncWithServer(json("calc", "soma", Map.of(), "{\"a\":1,\"b\":1}"));
        requestor.fireAndForget(json("calc", "fail", Map.of(), "{}"));
    }

    @Test
    void proxyModesComeFromTheSignature() throws Exception {
        broker = new Broker(dir);
        broker.register(Calc.class, Calc::new);
        CalcClient calc = broker.requestor().proxy(CalcClient.class);

        PollObject<Integer> poll = calc.somaLater(2, 3);
        assertEquals(5, poll.getResult());
        assertTrue(poll.isResultAvailable());

        CompletableFuture<Integer> result = new CompletableFuture<>();
        calc.somaCallback(4, 4, (r, e) -> result.complete(r));
        assertEquals(8, result.get(2, TimeUnit.SECONDS));

        CompletableFuture<RemotingException.Kind> error = new CompletableFuture<>();
        calc.failCallback((r, e) -> error.complete(e.kind()));
        assertEquals(RemotingException.Kind.APPLICATION, error.get(2, TimeUnit.SECONDS));

        calc.somaAck(1, 1);
        assertThrows(IllegalStateException.class, () -> calc.somaAckWithResult(1, 1));

        GhostClient ghost = broker.requestor().proxy(GhostClient.class);
        assertEquals(RemotingException.Kind.UNAVAILABLE, assertThrows(RemotingException.class, ghost::ack).kind(),
            "Sync with Server avisa se a entrega falhou");
        ghost.lost();
    }

    @Test
    void oneWayProxyReachesClientDependentObject() throws Exception {
        broker = new Broker(dir);
        broker.register(Cart.class, Cart::new);
        var requestor = broker.requestor();
        CartClient cart = requestor.proxy(CartClient.class);

        cart.add("carol", "a");
        Thread.sleep(200);
        assertEquals("2", text(requestor.invoke(json("cart", "add", Map.of(Invocation.CLIENT, "carol"), "{\"item\":\"b\"}"))),
            "o @Header X-Client-Id do proxy escolhe a instancia do cliente");
        assertThrows(IllegalStateException.class, () -> cart.addWithResult("x"));
    }

    @Test
    void clientDependentPassivatesAndReactivates() throws Exception {
        broker = new Broker(dir);
        broker.register(Cart.class, Cart::new);
        var requestor = broker.requestor();
        Map<String, String> alice = Map.of(Invocation.CLIENT, "alice");

        assertEquals("1", text(requestor.invoke(json("cart", "add", alice, "{\"item\":\"a\"}"))));
        assertEquals("1", text(requestor.invoke(json("cart", "add", Map.of(Invocation.CLIENT, "bob"), "{\"item\":\"b\"}"))));
        assertEquals("2", text(requestor.invoke(json("cart", "add", alice, "{\"item\":\"c\"}"))));

        Path file = dir.resolve("cart-alice.ser");
        long deadline = System.currentTimeMillis() + 3_000;
        while (!Files.exists(file) && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertTrue(Files.exists(file), "lease expirado deve passivar em disco");
        assertEquals("3", text(requestor.invoke(json("cart", "add", alice, "{\"item\":\"d\"}"))), "reativa com o estado anterior");
        assertFalse(Files.exists(file));

        assertEquals(RemotingException.Kind.BAD_REQUEST, assertThrows(RemotingException.class,
            () -> requestor.invoke(json("cart", "add", Map.of(), "{\"item\":\"x\"}"))).kind());
    }

    @Test
    void headerParametersComeFromContext() {
        broker = new Broker(dir);
        broker.register(Calc.class, Calc::new);
        var requestor = broker.requestor();

        assertEquals("21", text(requestor.invoke(json("calc", "scale", Map.of(Invocation.header("X-Factor"), "3"), "{\"a\":7}"))));
        assertEquals(RemotingException.Kind.BAD_REQUEST, assertThrows(RemotingException.class,
            () -> requestor.invoke(json("calc", "scale", Map.of(), "{\"a\":7}"))).kind());
        assertEquals(RemotingException.Kind.BAD_REQUEST, assertThrows(RemotingException.class,
            () -> requestor.invoke(json("calc", "scale", Map.of(Invocation.header("x-factor"), "abc"), "{\"a\":7}"))).kind());

        CalcClient calc = requestor.proxy(CalcClient.class);
        assertEquals(12L, calc.scale(4L, 3), "proxy manda o @Header no contexto e so o @Param no corpo binario");
    }

    private static int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    @Test
    void directBrokerResolvesAtLookupAndCallsTheNode() throws Exception {
        int lookupTcp = freePort(), lookupHttp = freePort(), nodeTcp = freePort(), nodeHttp = freePort();
        Broker lookup = new Broker(dir.resolve("lookup"));
        Broker node = new Broker(dir.resolve("node"));
        broker = new Broker(dir.resolve("client"));
        try {
            lookup.addPlugin(new TcpPlugin(lookupTcp));
            lookup.addPlugin(new HttpPlugin(lookupHttp));
            node.register(Calc.class, Calc::new);
            node.addPlugin(new TcpPlugin(nodeTcp));
            node.addPlugin(new HttpPlugin(nodeHttp));
            node.registerAt("localhost", lookupTcp);
            for (int i = 0; i < 50 && lookup.lookup().resolve("calc").isEmpty(); i++) {
                Thread.sleep(100);
            }
            ObjectReference ref = lookup.lookup().resolve("calc").getFirst();
            assertEquals(nodeTcp, ref.port("tcp"));
            assertEquals(nodeHttp, ref.port("http"));

            LookupClient client = new LookupClient("http://localhost:" + lookupHttp);
            broker.useLookup(client);
            CalcClient calc = broker.requestor().proxy(CalcClient.class);
            assertEquals(5, calc.soma(2, 3));
            assertEquals(URI.create("http://127.0.0.1:" + nodeHttp + "/calc/soma?a=1"), client.direct(URI.create("http://legado/calc/soma?a=1")));

            HttpClient http = HttpClient.newHttpClient();
            assertEquals(404, http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + lookupHttp + "/calc/soma?a=1&b=2")).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "o Lookup nao repassa chamadas");

            lookup.close();
            assertEquals(9, calc.soma(4, 5), "com o endereco em maos, a chamada nao passa pelo Lookup");
        } finally {
            lookup.close();
            node.close();
        }
    }

    @Test
    void httpHeaderReachesController() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        broker = new Broker(dir);
        broker.register(Calc.class, Calc::new);
        broker.addPlugin(new HttpPlugin(port));

        HttpClient http = HttpClient.newHttpClient();
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/calc/scale"))
            .POST(HttpRequest.BodyPublishers.ofString("{\"a\":5}"));
        HttpResponse<String> ok = http.send(request.copy().header("X-Factor", "4").build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, ok.statusCode());
        assertEquals("20", ok.body());
        assertEquals(400, http.send(request.build(), HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void lifecycleAnnotations() {
        broker = new Broker(dir);
        broker.register(Pool.class, Pool::new);
        int before = CREATED.get();
        for (int i = 0; i < 3; i++) {
            assertEquals("\"pong\"", text(broker.requestor().invoke(json("pool", "ping", Map.of(), "{}"))));
        }
        assertEquals(1, CREATED.get() - before, "@Pooled(size = 1) reaproveita a mesma instancia");
        assertThrows(IllegalArgumentException.class, () -> broker.register(Conflict.class, Conflict::new));
    }
}
