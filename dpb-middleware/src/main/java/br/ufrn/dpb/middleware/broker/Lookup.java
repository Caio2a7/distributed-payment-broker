package br.ufrn.dpb.middleware.broker;

import br.ufrn.dpb.middleware.marshaller.Marshaller;
import br.ufrn.dpb.middleware.transport.tcp.Connection;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * Lookup com Leasing: Object Id -> referencias absolutas dos nos que o hospedam.
 * Cada registro tem um lease renovado pelos HEARTBEATs do no; lease vencido = no removido.
 * Com varias referencias para o mesmo id, resolve() faz round robin.
 */
public class Lookup {
    private static final Logger LOGGER = Logger.getLogger(Lookup.class.getName());

    private static final class Lease {
        final ObjectReference ref;
        final Connection connection;
        final long durationMs;
        volatile long expiresAt;

        Lease(ObjectReference ref, Connection connection, long durationMs) {
            this.ref = ref;
            this.connection = connection;
            this.durationMs = durationMs;
            this.expiresAt = System.currentTimeMillis() + durationMs;
        }
    }

    private final Map<String, List<Lease>> leases = new ConcurrentHashMap<>();
    private final AtomicInteger next = new AtomicInteger();

    public void register(Connection connection, Marshaller.Registration registration) {
        for (String objectId : registration.objectIds()) {
            ObjectReference ref = new ObjectReference(connection.address(), objectId);
            leases.computeIfAbsent(objectId, k -> new CopyOnWriteArrayList<>())
                .add(new Lease(ref, connection, registration.leaseMs()));
            LOGGER.info(() -> "Lookup: bound " + ref + " (lease " + registration.leaseMs() + " ms)");
        }
    }

    public void renew(Connection connection) {
        long now = System.currentTimeMillis();
        leases.values().forEach(list -> list.stream()
            .filter(l -> l.connection == connection)
            .forEach(l -> l.expiresAt = now + l.durationMs));
    }

    public void unregister(Connection connection) {
        leases.values().forEach(list -> list.removeIf(l -> {
            boolean match = l.connection == connection;
            if (match) {
                LOGGER.info(() -> "Lookup: unbound " + l.ref + " (connection closed)");
            }
            return match;
        }));
    }

    public Connection resolve(String objectId) {
        long now = System.currentTimeMillis();
        List<Lease> live = leases.getOrDefault(objectId, List.of()).stream().filter(l -> l.expiresAt > now).toList();
        if (live.isEmpty()) {
            return null;
        }
        return live.get(Math.floorMod(next.getAndIncrement(), live.size())).connection;
    }

    /** Remove leases vencidos e fecha a conexao do no (ele reconecta e se registra de novo). */
    public void sweep() {
        long now = System.currentTimeMillis();
        List<Connection> expired = new ArrayList<>();
        leases.values().forEach(list -> list.removeIf(l -> {
            boolean dead = l.expiresAt <= now;
            if (dead) {
                LOGGER.warning(() -> "Lookup: lease expired for " + l.ref);
                expired.add(l.connection);
            }
            return dead;
        }));
        expired.forEach(Connection::close);
    }

    public List<String> references() {
        long now = System.currentTimeMillis();
        return leases.values().stream().flatMap(List::stream)
            .map(l -> l.ref + " (lease " + Math.max(0, l.expiresAt - now) + " ms)")
            .sorted().toList();
    }
}
