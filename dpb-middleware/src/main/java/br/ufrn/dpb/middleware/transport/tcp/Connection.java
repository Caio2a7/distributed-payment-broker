package br.ufrn.dpb.middleware.transport.tcp;

import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.channel.SingleSocketChannel;
import br.ufrn.dpb.middleware.marshaller.Marshaller;
import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.Message;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.io.Closeable;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * Conexao TCP bidirecional e multiplexada sobre um SingleSocketChannel.
 * Uma thread le o socket: REQUEST/ONEWAY/SYNC/REGISTER/HEARTBEAT vao para o Broker (lado servidor);
 * RESPONSE/ERROR/ACKs completam a requisicao pendente com o mesmo requestId (lado cliente).
 * Os dois lados podem ter ids iguais sem conflito: cada um so guarda em 'pending' os ids que gerou.
 */
public class Connection implements Closeable {
    private static final Logger LOGGER = Logger.getLogger(Connection.class.getName());
    public static final long TIMEOUT_MS = 5_000;

    private final SingleSocketChannel channel;
    private final Broker broker;
    private final String address;
    private final Map<Integer, CompletableFuture<Message>> pending = new ConcurrentHashMap<>();
    private final AtomicInteger ids = new AtomicInteger();
    private final AtomicBoolean closed = new AtomicBoolean();

    public Connection(SingleSocketChannel channel, Broker broker) {
        this.channel = channel;
        this.broker = broker;
        this.address = channel.remoteAddress();
    }

    public Connection start() {
        Thread.ofVirtual().name("dpb-conn-" + address).start(this::readLoop);
        return this;
    }

    public String address() {
        return address;
    }

    public boolean isOpen() {
        return !closed.get();
    }

    /** Lado cliente: envia uma invocacao a este peer conforme o modo. */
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

    /** Envia e aguarda a resposta correlacionada pelo requestId (com timeout). */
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
        try {
            channel.writeMessage(message);
            return true;
        } catch (IOException e) {
            close();
            return false;
        }
    }

    private void readLoop() {
        try {
            while (isOpen()) {
                Message message;
                try {
                    message = channel.readMessage();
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
            channel.close();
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
