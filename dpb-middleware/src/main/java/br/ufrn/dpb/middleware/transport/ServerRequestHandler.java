package br.ufrn.dpb.middleware.transport;

import br.ufrn.dpb.middleware.broker.Broker;

import java.io.IOException;

/**
 * Server Request Handler / Protocol Plug-In: recebe bytes de um protocolo, traduz para
 * Invocation (ou Message binaria) e entrega ao Broker. Cada protocolo e um plug-in.
 */
public interface ServerRequestHandler {
    void start(Broker broker) throws IOException;

    void stop();
}
