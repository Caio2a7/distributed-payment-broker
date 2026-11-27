package br.ufrn.dpb.middleware.transport;

import br.ufrn.dpb.middleware.broker.Broker;

import java.io.IOException;

public interface ServerRequestHandler {
    void start(Broker broker) throws IOException;

    void stop();
}
