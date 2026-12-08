package br.ufrn.dpb.authorizer.repository;

import br.ufrn.dpb.authorizer.model.Transaction;

import java.util.Optional;

public interface TransactionRepository {
    Optional<Transaction> findByFingerprint(String fingerprint);

    boolean saveIfAbsent(Transaction transaction);

    void remove(String fingerprint);
}
