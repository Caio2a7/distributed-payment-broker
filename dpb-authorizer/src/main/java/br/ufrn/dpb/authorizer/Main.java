package br.ufrn.dpb.authorizer;

import br.ufrn.dpb.authorizer.client.LedgerClient;
import br.ufrn.dpb.authorizer.controller.FeeController;
import br.ufrn.dpb.authorizer.controller.PaymentController;
import br.ufrn.dpb.authorizer.repository.InMemoryTransactionRepository;
import br.ufrn.dpb.authorizer.service.PaymentService;
import br.ufrn.dpb.middleware.DpbApplication;
import br.ufrn.dpb.middleware.interceptor.LoggingInterceptor;

import java.io.IOException;

public class Main {
    public static void main(String[] args) throws IOException {
        DpbApplication app = DpbApplication.create("AUTHORIZER", 32).interceptor(new LoggingInterceptor());
        String hmacSecret = "chave-secreta-broker-ufrn-2026";
        PaymentService paymentService = new PaymentService(new InMemoryTransactionRepository(), hmacSecret,
            app.requestor().proxy(LedgerClient.class), app.requestor());
        app.register(PaymentController.class, () -> new PaymentController(paymentService))
            .register(FeeController.class, () -> new FeeController(paymentService))
            .run(args);
    }
}
