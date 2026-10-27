package br.ufrn.dpb.authorizer.client;

import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.RemoteObject;

/** Interface do objeto remoto "ledger"; o Requestor gera o Client Proxy que a implementa. */
@RemoteObject(id = "ledger")
public interface LedgerClient {
    @MethodMapping(path = "credit")
    long credit(@Param(name = "mid") String mid, @Param(name = "amount") long amount);

    @MethodMapping(path = "refund")
    long refund(@Param(name = "mid") String mid, @Param(name = "amount") long amount);
}
