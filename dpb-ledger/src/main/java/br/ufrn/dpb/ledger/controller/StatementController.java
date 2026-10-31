package br.ufrn.dpb.ledger.controller;

import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.RemoteObject;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Objeto remoto "statement": CLIENT_DEPENDENT, uma instancia por cliente (contexto "client",
 * cabecalho X-Client-Id no HTTP). Sem uso por leaseMillis, o lease expira e a instancia e passivada em disco.
 */
@RemoteObject(id = "statement", lifecycle = RemoteObject.Lifecycle.CLIENT_DEPENDENT, leaseMillis = 15_000)
public class StatementController implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final int MAX_ENTRIES = 100;
    private final ArrayList<String> entries = new ArrayList<>();

    @MethodMapping(method = MethodMapping.HttpMethod.POST, path = "record")
    public synchronized void record(@Param(name = "entry") String entry) {
        if (entries.size() == MAX_ENTRIES) {
            entries.removeFirst();
        }
        entries.add(entry);
    }

    @MethodMapping(method = MethodMapping.HttpMethod.GET, path = "entries")
    public synchronized List<String> entries() {
        return List.copyOf(entries);
    }
}
