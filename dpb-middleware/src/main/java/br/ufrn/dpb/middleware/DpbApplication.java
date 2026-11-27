package br.ufrn.dpb.middleware;

import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.client.Requestor;
import br.ufrn.dpb.middleware.interceptor.InvocationInterceptor;
import br.ufrn.dpb.middleware.transport.ServerRequestHandler;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class DpbApplication {
    private final String name;
    private final Broker broker = new Broker();
    private final List<ServerRequestHandler> plugins = new ArrayList<>();
    private final List<Runnable> shutdownTasks = new ArrayList<>();

    private DpbApplication(String name) {
        this.name = name;
    }

    public static DpbApplication create(String name, int ansiColor) {
        String color = "\u001B[" + ansiColor + "m";
        System.setProperty("java.util.logging.SimpleFormatter.format",
            "%1$tT.%1$tL [" + color + name + "\u001B[0m] [" + color + "%4$s\u001B[0m] %3$s - %5$s%6$s%n");
        Logger.getLogger("").setLevel(Level.INFO);
        return new DpbApplication(name);
    }

    public DpbApplication interceptor(InvocationInterceptor interceptor) {
        broker.addInterceptor(interceptor);
        return this;
    }

    public DpbApplication plugin(ServerRequestHandler plugin) {
        plugins.add(plugin);
        return this;
    }

    public <T> DpbApplication register(Class<T> type, Supplier<? extends T> factory) {
        broker.register(type, factory);
        return this;
    }

    public <T> DpbApplication register(Class<T> type, Supplier<? extends T> factory, Executor executor) {
        broker.register(type, factory, executor);
        return this;
    }

    public DpbApplication onShutdown(Runnable task) {
        shutdownTasks.add(task);
        return this;
    }

    public Requestor requestor() {
        return broker.requestor();
    }

    // no com objetos remotos se registra no broker central: args [host porta] ou BROKER_HOST/BROKER_PORT
    public Broker run(String... args) throws IOException {
        for (ServerRequestHandler plugin : plugins) {
            broker.addPlugin(plugin);
        }
        if (!broker.objectIds().isEmpty()) {
            String host = args.length > 0 ? args[0] : System.getenv().getOrDefault("BROKER_HOST", "localhost");
            int port = Integer.parseInt(args.length > 1 ? args[1] : System.getenv().getOrDefault("BROKER_PORT", "9090"));
            broker.connect(host, port);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            broker.close();
            shutdownTasks.forEach(Runnable::run);
        }));
        Logger.getLogger(DpbApplication.class.getName()).info(() ->
            name + " started: objects " + broker.objectIds() + ", " + plugins.size() + " protocol plug-in(s)");
        return broker;
    }
}
