package br.ufrn.dpb.middleware.interceptor;

import br.ufrn.dpb.middleware.protocol.Invocation;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Invocation Interceptor: envolve toda invocacao (local ou encaminhada); chame next.get() para prosseguir. */
@FunctionalInterface
public interface InvocationInterceptor {
    CompletableFuture<byte[]> intercept(Invocation invocation, Supplier<CompletableFuture<byte[]>> next);
}
