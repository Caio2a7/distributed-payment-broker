package br.ufrn.dpb.authorizer.client;

import br.ufrn.dpb.middleware.annotation.Header;
import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.OneWay;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.RemoteObject;

@RemoteObject(id = "statement")
public interface StatementClient {
    @OneWay
    @MethodMapping(path = "record")
    void record(@Header(name = "X-Client-Id") String mid, @Param(name = "entry") String entry);
}
