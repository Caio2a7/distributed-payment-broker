package br.ufrn.dpb.authorizer;

import br.ufrn.dpb.authorizer.client.LedgerClient;
import br.ufrn.dpb.authorizer.client.StatementClient;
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
        PaymentService paymentService = new PaymentService(new InMemoryTransactionRepository(),
            app.config().secret("dpb.hmac-secret"), app.requestor().proxy(LedgerClient.class),
            app.requestor().proxy(StatementClient.class));
        app.register(PaymentController.class, () -> new PaymentController(paymentService))
            .register(FeeController.class, () -> new FeeController(paymentService))
            .run();
    }
}
