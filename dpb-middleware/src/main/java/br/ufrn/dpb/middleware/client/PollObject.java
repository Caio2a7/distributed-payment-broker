package br.ufrn.dpb.middleware.client;

import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.util.concurrent.CompletableFuture;

/** Poll Object: devolvido na hora; o cliente consulta depois se o resultado ja chegou. */
public final class PollObject<T> {
    private final CompletableFuture<T> future;

    PollObject(CompletableFuture<T> future) {
        this.future = future;
    }

    public boolean isResultAvailable() {
        return future.isDone();
    }

    /** Bloqueia se ainda nao chegou; lanca RemotingException se a invocacao falhou. */
    public T getResult() {
        try {
            return future.join();
        } catch (RuntimeException e) {
            throw RemotingException.of(e);
        }
    }
}
