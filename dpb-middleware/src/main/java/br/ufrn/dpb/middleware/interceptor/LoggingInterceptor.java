package br.ufrn.dpb.middleware.interceptor;

import br.ufrn.dpb.middleware.protocol.Invocation;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.logging.Logger;

/** Garante um traceId no Invocation Context (propagado entre nos) e registra destino, resultado e duracao. */
public class LoggingInterceptor implements InvocationInterceptor {
    private static final Logger LOGGER = Logger.getLogger(LoggingInterceptor.class.getName());

    @Override
    public CompletableFuture<byte[]> intercept(Invocation inv, Supplier<CompletableFuture<byte[]>> next) {
        String traceId = inv.context().computeIfAbsent(Invocation.TRACE_ID, k -> UUID.randomUUID().toString().substring(0, 8));
        long start = System.nanoTime();
        return next.get().whenComplete((result, error) -> LOGGER.info(() -> String.format("[trace=%s] %s/%s -> %s (%d ms)",
            traceId, inv.objectId(), inv.operation(),
            error == null ? "OK" : RemotingException.of(error).kind() + ": " + RemotingException.of(error).getMessage(),
            (System.nanoTime() - start) / 1_000_000)));
    }
}
