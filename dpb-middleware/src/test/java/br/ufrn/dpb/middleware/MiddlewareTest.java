package br.ufrn.dpb.middleware;

import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.RemoteObject;
import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.client.PollObject;
import br.ufrn.dpb.middleware.marshaller.BinaryCodec;
import br.ufrn.dpb.middleware.marshaller.Marshaller;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.RemotingException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.Serializable;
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
    }

    @RemoteObject(id = "calc", lifecycle = RemoteObject.Lifecycle.PER_REQUEST)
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

        @MethodMapping(path = "fail")
        public void fail() {
            throw new IllegalArgumentException("regra violada");
        }
    }

    @RemoteObject(id = "cart", lifecycle = RemoteObject.Lifecycle.CLIENT_DEPENDENT, leaseMillis = 100)
    public static class Cart implements Serializable {
        private final ArrayList<String> items = new ArrayList<>();

        @MethodMapping(path = "add")
        public synchronized int add(@Param(name = "item") String item) {
            items.add(item);
            return items.size();
        }
    }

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
}
