package br.ufrn.dpb.broker;

import br.ufrn.dpb.broker.server.GrpcPlugin;
import br.ufrn.dpb.middleware.DpbApplication;
import br.ufrn.dpb.middleware.config.RemoteConfig;
import br.ufrn.dpb.middleware.interceptor.LoggingInterceptor;
import br.ufrn.dpb.middleware.transport.http.HttpPlugin;
import br.ufrn.dpb.middleware.transport.tcp.TcpPlugin;
import br.ufrn.dpb.middleware.transport.udp.UdpPlugin;

import java.io.IOException;

public class Main {
    public static void main(String[] args) throws IOException {
        DpbApplication app = DpbApplication.create("BROKER", 33).interceptor(new LoggingInterceptor());
        RemoteConfig config = app.config();
        app.plugin(new TcpPlugin(config.getInt("dpb.tcp-port")))
            .plugin(new UdpPlugin(config.getInt("dpb.udp-port")))
            .plugin(new HttpPlugin(config.getInt("dpb.http-port")))
            .plugin(new GrpcPlugin(config.getInt("dpb.grpc-port")))
            .run();
    }
}
