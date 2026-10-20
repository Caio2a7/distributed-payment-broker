package br.ufrn.dpb.middleware.broker;

import br.ufrn.dpb.middleware.channel.SingleSocketChannel;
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
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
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

/**
 * Broker: ponto central do middleware. Os plug-ins entregam Invocations neutras a dispatch(),
 * que passa pelos interceptors e decide o destino: objeto local (Invoker) ou remoto
 * (Lookup no gateway, ou a conexao upstream num no). Tambem atende o protocolo de controle
 * binario (REGISTER, HEARTBEAT) e mantem a varredura de leases.
 */
public class Broker implements Closeable {
    private static final Logger LOGGER = Logger.getLogger(Broker.class.getName());
    private static final int LEASE_MS = 9_000;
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
    private volatile Connection upstream;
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

    /** Registra um objeto remoto cujas invocacoes rodam no executor dado (ex.: uma Singular Update Queue). */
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

    public Lookup lookup() {
        return lookup;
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

    private CompletableFuture<byte[]> route(Invocation inv, Mode mode) {
        if (invoker.hosts(inv.objectId())) {
            return local(inv, mode);
        }
        Connection target = lookup.resolve(inv.objectId());
        if (target == null) {
            target = upstream;
        }
        if (target == null) {
            return CompletableFuture.failedFuture(new RemotingException(RemotingException.Kind.UNAVAILABLE,
                "No node hosts object '" + inv.objectId() + "'"));
        }
        try {
            return target.call(inv, mode);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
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
        // ONEWAY e SYNC: confirmados assim que a invocacao foi aceita pelo executor do objeto
        return CompletableFuture.completedFuture(EMPTY);
    }

    /** Entrada do protocolo binario, comum a TCP, UDP e gRPC. 'from' e a conexao TCP ou null. */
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
                    // um no so atende o que hospeda: evita devolver ao gateway o que veio dele
                    if (from != null && from == upstream && !invoker.hosts(inv.objectId())) {
                        throw new RemotingException(RemotingException.Kind.NOT_FOUND, "Unknown object '" + inv.objectId() + "'");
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

    /**
     * Lado no: conecta ao gateway, registra os Object Ids hospedados (Lookup) e renova o lease
     * com HEARTBEATs a cada LEASE_MS/3. Se cair, reconecta. Thread nao-daemon: mantem a JVM viva.
     */
    public void connect(String host, int port) {
        Thread thread = new Thread(() -> connectLoop(host, port), "dpb-upstream");
        thread.start();
    }

    private void connectLoop(String host, int port) {
        while (running) {
            Connection connection = null;
            try {
                connection = new Connection(new SingleSocketChannel(host, port), this).start();
                Message ack = connection.request(Message.Type.REGISTER,
                    Marshaller.encodeRegistration(LEASE_MS, invoker.objectIds())).get();
                if (ack.getType() != Message.Type.REGISTER_ACK) {
                    throw Marshaller.decodeError(ack.getPayload());
                }
                upstream = connection;
                LOGGER.info(() -> "Registered " + invoker.objectIds() + " at " + host + ":" + port + " (lease " + LEASE_MS + " ms)");
                while (connection.isOpen()) {
                    Thread.sleep(LEASE_MS / 3);
                    connection.request(Message.Type.HEARTBEAT, EMPTY).get();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                LOGGER.warning(() -> "Gateway " + host + ":" + port + " unreachable (" + RemotingException.of(e).getMessage() + "), retrying in 2s");
            } finally {
                upstream = null;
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
        Connection current = upstream;
        if (current != null) {
            current.close();
        }
        scheduler.shutdownNow();
        workers.shutdown();
    }
}
