package br.ufrn.dpb.ledger.controller;

import br.ufrn.dpb.ledger.model.StatementEntry;
import br.ufrn.dpb.ledger.service.LedgerService;
import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.RemoteObject;

import java.util.List;

/** Objeto remoto "ledger": STATIC (uma instancia, criada no primeiro uso), executado na Singular Update Queue. */
@RemoteObject(id = "ledger", lifecycle = RemoteObject.Lifecycle.STATIC)
public class LedgerController {
    private final LedgerService ledgerService;

    public LedgerController(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @MethodMapping(method = MethodMapping.HttpMethod.POST, path = "credit")
    public long credit(@Param(name = "mid") String mid, @Param(name = "amount") long amount) {
        return ledgerService.credit(mid, amount);
    }

    @MethodMapping(method = MethodMapping.HttpMethod.POST, path = "refund")
    public long refund(@Param(name = "mid") String mid, @Param(name = "amount") long amount) {
        return ledgerService.refund(mid, amount);
    }

    /** Extrato: os ultimos "limit" lancamentos (credito e estorno) do lojista. */
    @MethodMapping(method = MethodMapping.HttpMethod.GET, path = "statement")
    public List<StatementEntry> statement(@Param(name = "mid") String mid, @Param(name = "limit") int limit) {
        return ledgerService.getStatement(mid, limit);
    }

    @MethodMapping(method = MethodMapping.HttpMethod.GET, path = "balance")
    public long balance(@Param(name = "mid") String mid) {
        return ledgerService.getBalance(mid);
    }
}
