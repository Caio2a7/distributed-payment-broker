package br.ufrn.dpb.broker;

import br.ufrn.dpb.broker.server.GrpcPlugin;
import br.ufrn.dpb.middleware.DpbApplication;
import br.ufrn.dpb.middleware.interceptor.LoggingInterceptor;
import br.ufrn.dpb.middleware.transport.http.HttpPlugin;
import br.ufrn.dpb.middleware.transport.tcp.TcpPlugin;
import br.ufrn.dpb.middleware.transport.udp.UdpPlugin;

import java.io.IOException;

public class Main {
    public static void main(String[] args) throws IOException {
        DpbApplication.create("BROKER", 33)
            .interceptor(new LoggingInterceptor())
            .plugin(new TcpPlugin(9090))
            .plugin(new UdpPlugin(9090))
            .plugin(new HttpPlugin(8080))
            .plugin(new GrpcPlugin(50051))
            .run(args);
    }
}
