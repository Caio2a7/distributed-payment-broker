package br.ufrn.dpb.middleware.client;

import br.ufrn.dpb.middleware.protocol.RemotingException;

/** Result Callback: chamado pelo middleware quando o resultado (ou o erro) chega. Um dos dois e null. */
@FunctionalInterface
public interface ResultCallback<T> {
    void onResult(T result, RemotingException error);
}
