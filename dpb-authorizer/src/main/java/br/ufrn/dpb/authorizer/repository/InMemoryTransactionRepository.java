package br.ufrn.dpb.authorizer.repository;

import br.ufrn.dpb.authorizer.model.Transaction;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryTransactionRepository implements TransactionRepository {
    private final ConcurrentHashMap<String, Transaction> transactions = new ConcurrentHashMap<>();

    @Override
    public Optional<Transaction> findByFingerprint(String fingerprint) {
        return Optional.ofNullable(fingerprint == null ? null : transactions.get(fingerprint));
    }

    @Override
    public boolean saveIfAbsent(Transaction transaction) {
        return transactions.putIfAbsent(transaction.getFingerprint(), transaction) == null;
    }

    @Override
    public void remove(String fingerprint) {
        transactions.remove(fingerprint);
    }
}
