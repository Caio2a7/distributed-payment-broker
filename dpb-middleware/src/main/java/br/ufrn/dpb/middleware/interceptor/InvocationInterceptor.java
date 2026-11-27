package br.ufrn.dpb.middleware.interceptor;

import br.ufrn.dpb.middleware.protocol.Invocation;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

@FunctionalInterface
public interface InvocationInterceptor {
    CompletableFuture<byte[]> intercept(Invocation invocation, Supplier<CompletableFuture<byte[]>> next);
}
