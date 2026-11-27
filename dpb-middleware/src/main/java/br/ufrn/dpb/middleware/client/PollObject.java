package br.ufrn.dpb.middleware.client;

import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.util.concurrent.CompletableFuture;

public final class PollObject<T> {
    private final CompletableFuture<T> future;

    PollObject(CompletableFuture<T> future) {
        this.future = future;
    }

    public boolean isResultAvailable() {
        return future.isDone();
    }

    public T getResult() {
        try {
            return future.join();
        } catch (RuntimeException e) {
            throw RemotingException.of(e);
        }
    }
}
