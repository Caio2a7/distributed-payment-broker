package br.ufrn.dpb.middleware.transport.tcp;

import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.channel.SingleSocketChannel;
import br.ufrn.dpb.middleware.transport.ServerRequestHandler;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.logging.Logger;

/** Plug-in TCP binario: cada socket aceito vira uma Connection (clientes e nos usam a mesma porta). */
public class TcpPlugin implements ServerRequestHandler {
    private static final Logger LOGGER = Logger.getLogger(TcpPlugin.class.getName());
    private final int port;
    private ServerSocket server;

    public TcpPlugin(int port) {
        this.port = port;
    }

    @Override
    public void start(Broker broker) throws IOException {
        server = new ServerSocket(port);
        Thread.ofPlatform().name("dpb-tcp-" + port).start(() -> {
            while (!server.isClosed()) {
                try {
                    Socket socket = server.accept();
                    new Connection(new SingleSocketChannel(socket), broker).start();
                } catch (IOException e) {
                    if (!server.isClosed()) {
                        LOGGER.warning(() -> "TCP accept failed: " + e.getMessage());
                    }
                }
            }
        });
        LOGGER.info(() -> "TCP plug-in listening on port " + port);
    }

    @Override
    public void stop() {
        try {
            server.close();
        } catch (IOException e) {
            LOGGER.fine(() -> "Error closing TCP plug-in: " + e.getMessage());
        }
    }
}
