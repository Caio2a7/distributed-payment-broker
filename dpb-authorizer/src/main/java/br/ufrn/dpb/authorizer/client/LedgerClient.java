package br.ufrn.dpb.authorizer.client;

import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.RemoteObject;

@RemoteObject(id = "ledger")
public interface LedgerClient {
    @MethodMapping(path = "credit")
    long credit(@Param(name = "mid") String mid, @Param(name = "amount") long amount, @Param(name = "fingerprint") String fingerprint);

    @MethodMapping(path = "refund")
    long refund(@Param(name = "mid") String mid, @Param(name = "amount") long amount, @Param(name = "fingerprint") String fingerprint);
}
