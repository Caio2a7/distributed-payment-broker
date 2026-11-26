package br.ufrn.dpb.ledger;

import br.ufrn.dpb.ledger.controller.LedgerController;
import br.ufrn.dpb.ledger.controller.StatementController;
import br.ufrn.dpb.ledger.model.Merchant;
import br.ufrn.dpb.ledger.repository.InMemoryMerchantRepository;
import br.ufrn.dpb.ledger.repository.MerchantRepository;
import br.ufrn.dpb.ledger.service.LedgerService;
import br.ufrn.dpb.middleware.DpbApplication;
import br.ufrn.dpb.middleware.interceptor.LoggingInterceptor;
import br.ufrn.dpb.middleware.transport.http.HttpPlugin;
import br.ufrn.dpb.middleware.transport.tcp.TcpPlugin;

import java.io.IOException;

public class Main {
    public static void main(String[] args) throws IOException {
        DpbApplication app = DpbApplication.create("LEDGER", 34).interceptor(new LoggingInterceptor());
        MerchantRepository merchantRepository = new InMemoryMerchantRepository();
        merchantRepository.save(new Merchant("100202604812345", "O Boticário", "77388007000157", 50_000_000L));
        merchantRepository.save(new Merchant("100202607965432", "Cacau Show", "04770521000144", 25_000_000L));
        merchantRepository.save(new Merchant("100202608409160", "Supermercados Nordestão", "08040916000109", 100_000_000L));
        merchantRepository.save(new Merchant("100202609745875", "Farmácias Globo", "07458751000190", 15_000_000L));
        merchantRepository.save(new Merchant("100202603927547", "Lojas Renner", "92754738000156", 80_000_000L));

        LedgerService ledgerService = new LedgerService(merchantRepository);

        // o ledger hospeda o Lookup: o dpb.lookup-host aponta para ele mesmo e ele se registra nele como os authorizers
        app.register(LedgerController.class, () -> new LedgerController(ledgerService))
            .register(StatementController.class, StatementController::new)
            .plugin(new TcpPlugin(app.config().getInt("dpb.tcp-port")))
            .plugin(new HttpPlugin(app.config().getInt("dpb.http-port")))
            .run();
    }
}
