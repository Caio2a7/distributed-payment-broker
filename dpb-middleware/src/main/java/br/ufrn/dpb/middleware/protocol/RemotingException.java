package br.ufrn.dpb.middleware.protocol;

import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;

/**
 * Remoting Error: separa erros de infraestrutura (UNAVAILABLE) e de requisicao
 * (BAD_REQUEST, NOT_FOUND) dos erros lancados pelo proprio objeto remoto (APPLICATION).
 */
public class RemotingException extends RuntimeException {
    public enum Kind {
        BAD_REQUEST(400),
        NOT_FOUND(404),
        APPLICATION(422),
        UNAVAILABLE(503);

        public final int httpStatus;

        Kind(int httpStatus) {
            this.httpStatus = httpStatus;
        }
    }

    private final Kind kind;

    public RemotingException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    public static RemotingException of(Throwable t) {
        while ((t instanceof CompletionException || t instanceof ExecutionException) && t.getCause() != null) {
            t = t.getCause();
        }
        if (t instanceof RemotingException r) {
            return r;
        }
        if (t instanceof TimeoutException) {
            return new RemotingException(Kind.UNAVAILABLE, "Timeout waiting for remote response");
        }
        if (t instanceof RejectedExecutionException) {
            return new RemotingException(Kind.UNAVAILABLE, "Server overloaded: " + t.getMessage());
        }
        return new RemotingException(Kind.UNAVAILABLE, t.getClass().getSimpleName() + ": " + t.getMessage());
    }
}
