package br.ufrn.dpb.middleware.transport.tcp;

import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.marshaller.Marshaller;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.Message;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Logger;

// Single-Socket Channel: uma conexao TCP por no, cada mensagem precedida de um i32 com o tamanho
public class Connection implements Closeable {
    private static final Logger LOGGER = Logger.getLogger(Connection.class.getName());
    public static final long TIMEOUT_MS = 5_000;
    private static final int MAX_FRAME = 65536;

    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;
    // ReentrantLock em vez de synchronized: nao prende (pin) a virtual thread ao carrier
    private final ReentrantLock writeLock = new ReentrantLock();
    private final Broker broker;
    private final String address;
    private final Map<Integer, CompletableFuture<Message>> pending = new ConcurrentHashMap<>();
    private final AtomicInteger ids = new AtomicInteger();
    private final AtomicBoolean closed = new AtomicBoolean();

    public Connection(Socket socket, Broker broker) throws IOException {
        socket.setKeepAlive(true);
        socket.setTcpNoDelay(true);
        this.socket = socket;
        this.in = new DataInputStream(socket.getInputStream());
        this.out = new DataOutputStream(socket.getOutputStream());
        this.broker = broker;
        this.address = socket.getInetAddress().getHostAddress() + ":" + socket.getPort();
    }

    public Connection start() {
        Thread.ofVirtual().name("dpb-conn-" + address).start(this::readLoop);
        return this;
    }

    public String address() {
        return address;
    }

    public String host() {
        return socket.getInetAddress().getHostAddress();
    }

    public boolean isOpen() {
        return !closed.get();
    }

    public CompletableFuture<byte[]> call(Invocation inv, Broker.Mode mode) {
        byte[] payload = Marshaller.encodeInvocation(inv);
        if (mode == Broker.Mode.ONEWAY) {
            send(new Message(Message.Type.ONEWAY, ids.incrementAndGet(), payload));
            return isOpen() ? CompletableFuture.completedFuture(new byte[0]) : CompletableFuture.failedFuture(lost());
        }
        Message.Type type = mode == Broker.Mode.SYNC ? Message.Type.SYNC : Message.Type.REQUEST;
        return request(type, payload).thenApply(reply -> {
            if (reply.getType() == Message.Type.ERROR) {
                throw Marshaller.decodeError(reply.getPayload());
            }
            return reply.getPayload();
        });
    }

    public CompletableFuture<Message> request(Message.Type type, byte[] payload) {
        int id = ids.incrementAndGet();
        CompletableFuture<Message> future = new CompletableFuture<>();
        pending.put(id, future);
        future.orTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS).whenComplete((r, e) -> pending.remove(id));
        if (!send(new Message(type, id, payload))) {
            future.completeExceptionally(lost());
        }
        return future;
    }

    public boolean send(Message message) {
        byte[] bytes = Marshaller.marshall(message);
        writeLock.lock();
        try {
            out.writeInt(bytes.length);
            out.write(bytes);
            out.flush();
            return true;
        } catch (IOException e) {
            close();
            return false;
        } finally {
            writeLock.unlock();
        }
    }

    // so a thread do readLoop le, por isso a leitura nao precisa de lock
    private Message read() throws IOException {
        int length = in.readInt();
        if (length <= 0 || length > MAX_FRAME) {
            throw new IOException("Invalid frame length: " + length);
        }
        byte[] data = new byte[length];
        in.readFully(data);
        return Marshaller.unmarshall(data, length);
    }

    private void readLoop() {
        try {
            while (isOpen()) {
                Message message;
                try {
                    message = read();
                } catch (RemotingException e) {
                    send(new Message(Message.Type.ERROR, 0, Marshaller.encodeError(e)));
                    continue;
                }
                switch (message.getType()) {
                    case RESPONSE, ERROR, HEARTBEAT_ACK, REGISTER_ACK -> {
                        CompletableFuture<Message> future = pending.get(message.getRequestId());
                        if (future != null) {
                            future.complete(message);
                        }
                    }
                    default -> broker.handle(message, this::send, this);
                }
            }
        } catch (IOException e) {
            LOGGER.fine(() -> "Connection " + address + " closed: " + e.getMessage());
        } finally {
            close();
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            socket.close();
        } catch (IOException e) {
            LOGGER.fine(() -> "Error closing " + address + ": " + e.getMessage());
        }
        pending.values().forEach(f -> f.completeExceptionally(lost()));
        broker.lookup().unregister(this);
    }

    private RemotingException lost() {
        return new RemotingException(RemotingException.Kind.UNAVAILABLE, "Connection to " + address + " lost");
    }
}
