package br.ufrn.dpb.ledger;

import br.ufrn.dpb.ledger.controller.AccountController;
import br.ufrn.dpb.ledger.controller.LedgerController;
import br.ufrn.dpb.ledger.controller.StatementController;
import br.ufrn.dpb.ledger.repository.WriteAheadLog;
import br.ufrn.dpb.ledger.service.AccountService;
import br.ufrn.dpb.ledger.service.LedgerService;
import br.ufrn.dpb.middleware.DpbApplication;
import br.ufrn.dpb.middleware.interceptor.LoggingInterceptor;
import br.ufrn.dpb.middleware.transport.http.HttpPlugin;
import br.ufrn.dpb.middleware.transport.tcp.TcpPlugin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.logging.Logger;

public class Main {
    public static void main(String[] args) throws IOException {
        DpbApplication app = DpbApplication.create("LEDGER", 34).interceptor(new LoggingInterceptor());

        WriteAheadLog log = new WriteAheadLog(Path.of(app.config().get("dpb.wal-path")));
        LedgerService ledgerService = new LedgerService(log);
        AccountService accountService = new AccountService(log, ledgerService::merchantCount);
        int events = log.replay();
        Logger.getLogger(Main.class.getName()).info(() -> "Write-Ahead Log: " + events + " eventos reaplicados, "
            + ledgerService.merchantCount() + " lojistas");

        app.register(LedgerController.class, () -> new LedgerController(ledgerService))
            .register(AccountController.class, () -> new AccountController(accountService))
            .register(StatementController.class, StatementController::new)
            .plugin(new TcpPlugin(app.config().getInt("dpb.tcp-port")))
            .plugin(new HttpPlugin(app.config().getInt("dpb.http-port")))
            .run();
    }
}
