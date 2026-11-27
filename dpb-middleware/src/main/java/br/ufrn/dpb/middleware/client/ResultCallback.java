package br.ufrn.dpb.middleware.client;

import br.ufrn.dpb.middleware.protocol.RemotingException;

@FunctionalInterface
public interface ResultCallback<T> {
    void onResult(T result, RemotingException error);
}
