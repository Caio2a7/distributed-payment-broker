package br.ufrn.dpb.middleware.broker;

import br.ufrn.dpb.middleware.client.Requestor;
import br.ufrn.dpb.middleware.interceptor.InvocationInterceptor;
import br.ufrn.dpb.middleware.invoker.Invoker;
import br.ufrn.dpb.middleware.marshaller.Marshaller;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.Message;
import br.ufrn.dpb.middleware.protocol.RemotingException;
import br.ufrn.dpb.middleware.transport.ServerRequestHandler;
import br.ufrn.dpb.middleware.transport.tcp.Connection;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;

public class Broker implements Closeable {
    private static final Logger LOGGER = Logger.getLogger(Broker.class.getName());
    private static final int LEASE_MS = 9_000;
    private static final int CONNECT_TIMEOUT_MS = 2_000;
    private static final byte[] EMPTY = new byte[0];

    public enum Mode { TWOWAY, ONEWAY, SYNC }

    private final Invoker invoker;
    private final Lookup lookup = new Lookup();
    private final Requestor requestor = new Requestor(this);
    private final List<InvocationInterceptor> interceptors = new CopyOnWriteArrayList<>();
    private final List<ServerRequestHandler> plugins = new CopyOnWriteArrayList<>();
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "dpb-leases");
        t.setDaemon(true);
        return t;
    });
    // conexao com o Lookup, so para REGISTER e HEARTBEAT
    private volatile Connection registry;
    private volatile LookupClient lookupClient;
    // uma conexao direta por no chamado, multiplexada entre todas as chamadas
    private final Map<String, Connection> peers = new ConcurrentHashMap<>();
    private volatile boolean running = true;

    public Broker() {
        this(Path.of(System.getProperty("java.io.tmpdir"), "dpb-passivation"));
    }

    public Broker(Path passivationDir) {
        this.invoker = new Invoker(passivationDir);
        scheduler.scheduleAtFixedRate(() -> {
            invoker.sweep();
            lookup.sweep();
        }, 1, 1, TimeUnit.SECONDS);
    }

    public <T> void register(Class<T> type, Supplier<? extends T> factory) {
        register(type, factory, workers);
    }

    public <T> void register(Class<T> type, Supplier<? extends T> factory, Executor executor) {
        invoker.register(type, factory, executor);
    }

    public void addInterceptor(InvocationInterceptor interceptor) {
        interceptors.add(interceptor);
    }

    public void addPlugin(ServerRequestHandler plugin) throws IOException {
        plugin.start(this);
        plugins.add(plugin);
    }

    public Requestor requestor() {
        return requestor;
    }

    public void useLookup(LookupClient client) {
        this.lookupClient = client;
    }

    public Lookup lookup() {
        return lookup;
    }

    public Set<String> objectIds() {
        return invoker.objectIds();
    }

    public CompletableFuture<byte[]> dispatch(Invocation inv, Mode mode) {
        return proceed(0, inv, mode);
    }

    private CompletableFuture<byte[]> proceed(int index, Invocation inv, Mode mode) {
        if (index == interceptors.size()) {
            return route(inv, mode);
        }
        try {
            return interceptors.get(index).intercept(inv, () -> proceed(index + 1, inv, mode));
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    // Direct Broker: objeto local executa aqui, o resto vai direto ao no que o Lookup indicar
    private CompletableFuture<byte[]> route(Invocation inv, Mode mode) {
        if (invoker.hosts(inv.objectId())) {
            return local(inv, mode);
        }
        LookupClient client = lookupClient;
        if (client == null) {
            return CompletableFuture.failedFuture(new RemotingException(RemotingException.Kind.UNAVAILABLE,
                "No node hosts object '" + inv.objectId() + "'"));
        }
        try {
            return peer(client.resolve(inv.objectId())).call(inv, mode).whenComplete((r, e) -> {
                if (e != null && RemotingException.of(e).kind() == RemotingException.Kind.UNAVAILABLE) {
                    client.evict(inv.objectId());
                }
            });
        } catch (RuntimeException e) {
            client.evict(inv.objectId());
            return CompletableFuture.failedFuture(e);
        }
    }

    private Connection peer(ObjectReference ref) {
        int port = ref.port("tcp");
        return peers.compute(ref.host() + ":" + port, (address, current) -> {
            if (current != null && current.isOpen()) {
                return current;
            }
            try {
                Socket socket = new Socket();
                socket.connect(new InetSocketAddress(ref.host(), port), CONNECT_TIMEOUT_MS);
                LOGGER.info(() -> "Direct connection to " + address);
                return new Connection(socket, this).start();
            } catch (IOException e) {
                throw new RemotingException(RemotingException.Kind.UNAVAILABLE, "Node " + address + " unreachable: " + e.getMessage());
            }
        });
    }

    private CompletableFuture<byte[]> local(Invocation inv, Mode mode) {
        CompletableFuture<byte[]> result = new CompletableFuture<>();
        try {
            invoker.executor(inv.objectId()).execute(() -> {
                try {
                    result.complete(invoker.invoke(inv));
                } catch (Throwable t) {
                    result.completeExceptionally(t);
                }
            });
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(RemotingException.of(e));
        }
        if (mode == Mode.TWOWAY) {
            return result;
        }
        if (mode == Mode.ONEWAY) {
            result.whenComplete((r, e) -> {
                if (e != null) {
                    LOGGER.warning(() -> "One-way " + inv.objectId() + "/" + inv.operation() + " failed: " + e.getMessage());
                }
            });
        }
        return CompletableFuture.completedFuture(EMPTY);
    }

    public void handle(Message message, Consumer<Message> reply, Connection from) {
        int id = message.getRequestId();
        switch (message.getType()) {
            case HEARTBEAT -> {
                lookup.renew(from);
                reply.accept(new Message(Message.Type.HEARTBEAT_ACK, id, EMPTY));
            }
            case REGISTER -> {
                try {
                    if (from == null) {
                        throw new RemotingException(RemotingException.Kind.BAD_REQUEST, "REGISTER requires a TCP connection");
                    }
                    lookup.register(from, Marshaller.decodeRegistration(message.getPayload()));
                    reply.accept(new Message(Message.Type.REGISTER_ACK, id, EMPTY));
                } catch (RemotingException e) {
                    reply.accept(error(id, e));
                }
            }
            case REQUEST, ONEWAY, SYNC -> {
                Mode mode = message.getType() == Message.Type.REQUEST ? Mode.TWOWAY
                    : message.getType() == Message.Type.ONEWAY ? Mode.ONEWAY : Mode.SYNC;
                CompletableFuture<byte[]> result;
                try {
                    Invocation inv = Marshaller.decodeInvocation(message.getPayload());
                    // Direct Broker: o no so atende o que hospeda, nunca repassa
                    if (!invoker.hosts(inv.objectId())) {
                        throw new RemotingException(RemotingException.Kind.NOT_FOUND, "Object '" + inv.objectId() + "' is not hosted here");
                    }
                    result = dispatch(inv, mode);
                } catch (RemotingException e) {
                    result = CompletableFuture.failedFuture(e);
                }
                if (mode != Mode.ONEWAY) {
                    result.whenComplete((body, e) -> reply.accept(e == null
                        ? new Message(Message.Type.RESPONSE, id, body)
                        : error(id, RemotingException.of(e))));
                }
            }
            default -> reply.accept(error(id, new RemotingException(RemotingException.Kind.BAD_REQUEST,
                "Unexpected message type " + message.getType())));
        }
    }

    // Self-Registration: o no avisa o Lookup que objetos hospeda e em que portas, e renova o lease
    public void registerAt(String host, int port) {
        Thread thread = new Thread(() -> registerLoop(host, port), "dpb-registry");
        thread.start();
    }

    private Map<String, Integer> ports() {
        Map<String, Integer> ports = new TreeMap<>();
        plugins.forEach(p -> ports.put(p.protocol(), p.port()));
        return ports;
    }

    private void registerLoop(String host, int port) {
        while (running) {
            Connection connection = null;
            try {
                connection = new Connection(new Socket(host, port), this).start();
                Message ack = connection.request(Message.Type.REGISTER,
                    Marshaller.encodeRegistration(LEASE_MS, ports(), invoker.objectIds())).get();
                if (ack.getType() != Message.Type.REGISTER_ACK) {
                    throw Marshaller.decodeError(ack.getPayload());
                }
                registry = connection;
                LOGGER.info(() -> "Registered " + invoker.objectIds() + " " + ports() + " at Lookup " + host + ":" + port + " (lease " + LEASE_MS + " ms)");
                while (connection.isOpen()) {
                    Thread.sleep(LEASE_MS / 3);
                    connection.request(Message.Type.HEARTBEAT, EMPTY).get();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                LOGGER.warning(() -> "Lookup " + host + ":" + port + " unreachable (" + RemotingException.of(e).getMessage() + "), retrying in 2s");
            } finally {
                registry = null;
                if (connection != null) {
                    connection.close();
                }
            }
            try {
                Thread.sleep(2_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static Message error(int id, RemotingException e) {
        return new Message(Message.Type.ERROR, id, Marshaller.encodeError(e));
    }

    @Override
    public void close() {
        running = false;
        plugins.forEach(ServerRequestHandler::stop);
        Connection current = registry;
        if (current != null) {
            current.close();
        }
        peers.values().forEach(Connection::close);
        scheduler.shutdownNow();
        workers.shutdown();
    }
}
