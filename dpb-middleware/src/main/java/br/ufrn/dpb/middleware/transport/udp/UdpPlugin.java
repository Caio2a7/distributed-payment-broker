package br.ufrn.dpb.middleware.transport.udp;

import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.marshaller.Marshaller;
import br.ufrn.dpb.middleware.protocol.Message;
import br.ufrn.dpb.middleware.protocol.RemotingException;
import br.ufrn.dpb.middleware.transport.ServerRequestHandler;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketAddress;
import java.util.function.Consumer;
import java.util.logging.Logger;

/** Plug-in UDP binario: um datagrama = uma mensagem (sem prefixo de tamanho); a resposta volta ao remetente. */
public class UdpPlugin implements ServerRequestHandler {
    private static final Logger LOGGER = Logger.getLogger(UdpPlugin.class.getName());
    private static final int MAX_DATAGRAM = 8192;
    private final int port;
    private DatagramSocket socket;

    public UdpPlugin(int port) {
        this.port = port;
    }

    @Override
    public void start(Broker broker) throws IOException {
        socket = new DatagramSocket(port);
        Thread.ofPlatform().name("dpb-udp-" + port).start(() -> {
            byte[] buffer = new byte[MAX_DATAGRAM];
            while (!socket.isClosed()) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);
                    Consumer<Message> reply = replyTo(packet.getSocketAddress());
                    try {
                        broker.handle(Marshaller.unmarshall(packet.getData(), packet.getLength()), reply, null);
                    } catch (RemotingException e) {
                        reply.accept(new Message(Message.Type.ERROR, 0, Marshaller.encodeError(e)));
                    }
                } catch (IOException e) {
                    if (!socket.isClosed()) {
                        LOGGER.warning(() -> "UDP receive failed: " + e.getMessage());
                    }
                }
            }
        });
        LOGGER.info(() -> "UDP plug-in listening on port " + port);
    }

    private Consumer<Message> replyTo(SocketAddress address) {
        return message -> {
            byte[] data = Marshaller.marshall(message);
            try {
                socket.send(new DatagramPacket(data, data.length, address));
            } catch (IOException e) {
                LOGGER.warning(() -> "UDP reply to " + address + " failed: " + e.getMessage());
            }
        };
    }

    @Override
    public void stop() {
        socket.close();
    }
}
