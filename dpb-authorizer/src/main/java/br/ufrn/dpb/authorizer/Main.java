package br.ufrn.dpb.authorizer;

import br.ufrn.dpb.authorizer.client.LedgerClient;
import br.ufrn.dpb.authorizer.controller.FeeController;
import br.ufrn.dpb.authorizer.controller.PaymentController;
import br.ufrn.dpb.authorizer.repository.InMemoryTransactionRepository;
import br.ufrn.dpb.authorizer.service.PaymentService;
import br.ufrn.dpb.middleware.broker.Broker;
import br.ufrn.dpb.middleware.interceptor.LoggingInterceptor;

import java.util.logging.Level;
import java.util.logging.Logger;

public class Main {
    public static void main(String[] args) {
        String gatewayHost = args.length > 0 ? args[0] : System.getenv().getOrDefault("GATEWAY_HOST", "localhost");
        int gatewayPort = args.length > 1 ? Integer.parseInt(args[1]) : Integer.parseInt(System.getenv().getOrDefault("GATEWAY_PORT", "9090"));
        String hmacSecret = "chave-secreta-broker-ufrn-2026";

        System.setProperty("java.util.logging.SimpleFormatter.format",
            "%1$tT.%1$tL [\u001B[32mAUTHORIZER\u001B[0m] [\u001B[32m%4$s\u001B[0m] %3$s - %5$s%6$s%n");
        Logger.getLogger("").setLevel(Level.INFO);

        Broker broker = new Broker();
        broker.addInterceptor(new LoggingInterceptor());
        PaymentService paymentService = new PaymentService(new InMemoryTransactionRepository(), hmacSecret,
            broker.requestor().proxy(LedgerClient.class), broker.requestor());
        broker.register(PaymentController.class, () -> new PaymentController(paymentService));
        broker.register(FeeController.class, () -> new FeeController(paymentService));
        broker.connect(gatewayHost, gatewayPort);

        Runtime.getRuntime().addShutdownHook(new Thread(broker::close));
    }
}
