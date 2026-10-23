package br.ufrn.dpb.gateway;

import br.ufrn.dpb.gateway.server.GrpcPlugin;
import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.interceptor.LoggingInterceptor;
import br.ufrn.dpb.middleware.transport.http.HttpPlugin;
import br.ufrn.dpb.middleware.transport.tcp.TcpPlugin;
import br.ufrn.dpb.middleware.transport.udp.UdpPlugin;

import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * O gateway nao hospeda objetos: e um Broker com quatro Protocol Plug-Ins e o Lookup.
 * Toda invocacao recebida e encaminhada ao no que registrou o Object Id.
 */
public class Main {
    public static void main(String[] args) throws IOException {
        System.setProperty("java.util.logging.SimpleFormatter.format",
            "%1$tT.%1$tL [\u001B[33mGATEWAY\u001B[0m] [\u001B[33m%4$s\u001B[0m] %3$s - %5$s%6$s%n");
        Logger.getLogger("").setLevel(Level.INFO);

        Broker broker = new Broker();
        broker.addInterceptor(new LoggingInterceptor());
        broker.addPlugin(new TcpPlugin(9090));
        broker.addPlugin(new UdpPlugin(9090));
        broker.addPlugin(new HttpPlugin(8080));
        broker.addPlugin(new GrpcPlugin(50051));

        Runtime.getRuntime().addShutdownHook(new Thread(broker::close));
    }
}
