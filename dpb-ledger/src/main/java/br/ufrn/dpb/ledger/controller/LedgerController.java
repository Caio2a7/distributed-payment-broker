package br.ufrn.dpb.ledger.controller;

import br.ufrn.dpb.ledger.model.StatementEntry;
import br.ufrn.dpb.ledger.service.LedgerService;
import br.ufrn.dpb.middleware.annotation.Header;
import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.RemoteObject;
import br.ufrn.dpb.middleware.annotation.Static;

import java.util.List;

@RemoteObject(id = "ledger")
@Static
public class LedgerController {
    private final LedgerService ledgerService;

    public LedgerController(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @MethodMapping(method = MethodMapping.HttpMethod.POST, path = "credit")
    public long credit(@Param(name = "mid") String mid, @Param(name = "amount") long amount,
                       @Param(name = "fingerprint") String fingerprint) {
        return ledgerService.credit(mid, amount, fingerprint);
    }

    @MethodMapping(method = MethodMapping.HttpMethod.POST, path = "refund")
    public long refund(@Param(name = "mid") String mid, @Param(name = "amount") long amount,
                       @Param(name = "fingerprint") String fingerprint) {
        return ledgerService.refund(mid, amount, fingerprint);
    }

    @MethodMapping(method = MethodMapping.HttpMethod.GET, path = "statement")
    public List<StatementEntry> statement(@Header(name = "X-Merchant-Id") String mid, @Param(name = "limit") int limit) {
        return ledgerService.getStatement(mid, limit);
    }

    @MethodMapping(method = MethodMapping.HttpMethod.GET, path = "balance")
    public long balance(@Header(name = "X-Merchant-Id") String mid) {
        return ledgerService.getBalance(mid);
    }
}
