package br.ufrn.dpb.gateway.server;

import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.marshaller.Marshaller;
import br.ufrn.dpb.middleware.protocol.Message;
import br.ufrn.dpb.middleware.protocol.RemotingException;
import br.ufrn.dpb.middleware.transport.ServerRequestHandler;
import io.grpc.MethodDescriptor;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.ServerServiceDefinition;
import io.grpc.stub.ServerCalls;
import io.grpc.stub.StreamObserver;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Plug-in gRPC escrito fora do middleware: prova que novos protocolos entram sem mexer nele.
 * Stream bidirecional de bytes; cada item e uma mensagem binaria igual a do TCP/UDP.
 */
public class GrpcPlugin implements ServerRequestHandler {
    private static final Logger LOGGER = Logger.getLogger(GrpcPlugin.class.getName());
    private final int port;
    private Server server;

    public GrpcPlugin(int port) {
        this.port = port;
    }

    @Override
    public void start(Broker broker) throws IOException {
        MethodDescriptor.Marshaller<byte[]> bytes = new MethodDescriptor.Marshaller<>() {
            @Override
            public InputStream stream(byte[] value) {
                return new ByteArrayInputStream(value);
            }

            @Override
            public byte[] parse(InputStream stream) {
                try {
                    return stream.readAllBytes();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        };
        MethodDescriptor<byte[], byte[]> method = MethodDescriptor.<byte[], byte[]>newBuilder()
            .setType(MethodDescriptor.MethodType.BIDI_STREAMING)
            .setFullMethodName(MethodDescriptor.generateFullMethodName("payment.PaymentService", "ProcessPaymentStream"))
            .setRequestMarshaller(bytes)
            .setResponseMarshaller(bytes)
            .build();
        ServerServiceDefinition service = ServerServiceDefinition.builder("payment.PaymentService")
            .addMethod(method, ServerCalls.asyncBidiStreamingCall(responses -> new Stream(broker, responses)))
            .build();
        server = ServerBuilder.forPort(port)
            .executor(Executors.newVirtualThreadPerTaskExecutor())
            .addService(service)
            .build()
            .start();
        LOGGER.info(() -> "gRPC plug-in listening on port " + port);
    }

    /** Fecha o stream de resposta so quando o cliente terminou e todas as respostas pendentes sairam. */
    private static final class Stream implements StreamObserver<byte[]> {
        private final Broker broker;
        private final StreamObserver<byte[]> responses;
        private int pending;
        private boolean clientDone;

        Stream(Broker broker, StreamObserver<byte[]> responses) {
            this.broker = broker;
            this.responses = responses;
        }

        @Override
        public void onNext(byte[] data) {
            Consumer<Message> reply = message -> respond(Marshaller.marshall(message));
            Message message;
            try {
                message = Marshaller.unmarshall(data, data.length);
            } catch (RemotingException e) {
                track();
                reply.accept(new Message(Message.Type.ERROR, 0, Marshaller.encodeError(e)));
                return;
            }
            if (message.getType() != Message.Type.ONEWAY) {
                track();
            }
            broker.handle(message, reply, null);
        }

        private synchronized void track() {
            pending++;
        }

        private synchronized void respond(byte[] data) {
            pending--;
            try {
                responses.onNext(data);
            } catch (RuntimeException e) {
                LOGGER.fine(() -> "gRPC client went away: " + e.getMessage());
            }
            completeIfDone();
        }

        @Override
        public void onError(Throwable t) {
            LOGGER.fine(() -> "gRPC stream error: " + t.getMessage());
        }

        @Override
        public synchronized void onCompleted() {
            clientDone = true;
            completeIfDone();
        }

        private void completeIfDone() {
            if (clientDone && pending <= 0) {
                try {
                    responses.onCompleted();
                } catch (RuntimeException e) {
                    LOGGER.fine(() -> "gRPC stream already closed: " + e.getMessage());
                }
            }
        }
    }

    @Override
    public void stop() {
        if (server != null) {
            server.shutdown();
        }
    }
}
