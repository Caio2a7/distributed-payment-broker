package br.ufrn.dpb.ledger.service;

import br.ufrn.dpb.ledger.model.Merchant;
import br.ufrn.dpb.ledger.model.StatementEntry;
import br.ufrn.dpb.ledger.repository.MerchantRepository;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

public class LedgerService {
    private static final Logger LOGGER = Logger.getLogger(LedgerService.class.getName());
    private final MerchantRepository merchantRepository;
    // o ledger e o unico no com estado, entao e ele quem barra a mesma transacao vinda de authorizers diferentes
    private final Set<String> appliedFingerprints = ConcurrentHashMap.newKeySet();

    public LedgerService(MerchantRepository merchantRepository) {
        this.merchantRepository = merchantRepository;
    }

    public long credit(String mid, long amount, String fingerprint) {
        Merchant merchant = merchantRepository.findByMid(mid)
                .orElseThrow(() -> new IllegalArgumentException("Merchant with mid " + mid + " not found"));
        once(fingerprint, () -> merchant.credit(amount));
        LOGGER.info(() -> "Credit applied: mid=" + mid + ", amount=" + amount + ", newBalance=" + merchant.getBalance());
        return merchant.getBalance();
    }

    public long refund(String mid, long amount, String fingerprint) {
        Merchant merchant = merchantRepository.findByMid(mid)
                .orElseThrow(() -> new IllegalArgumentException("Merchant with mid " + mid + " not found"));
        once(fingerprint, () -> merchant.refund(amount));
        LOGGER.info(() -> "Refund applied: mid=" + mid + ", amount=" + amount + ", newBalance=" + merchant.getBalance());
        return merchant.getBalance();
    }

    private void once(String fingerprint, Runnable operation) {
        if (fingerprint == null || fingerprint.isBlank()) {
            throw new IllegalArgumentException("fingerprint is required");
        }
        if (!appliedFingerprints.add(fingerprint)) {
            throw new IllegalArgumentException("Transaction with fingerprint " + fingerprint + " already processed");
        }
        try {
            operation.run();
        } catch (RuntimeException e) {
            // operacao recusada (ex.: saldo insuficiente) nao movimentou nada, entao pode ser tentada de novo
            appliedFingerprints.remove(fingerprint);
            throw e;
        }
    }

    public List<StatementEntry> getStatement(String mid, int limit) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("limit must be between 1 and 100");
        }
        return merchantRepository.findByMid(mid)
                .orElseThrow(() -> new IllegalArgumentException("Merchant with mid " + mid + " not found"))
                .getStatement(limit);
    }

    public long getBalance(String mid) {
        Merchant merchant = merchantRepository.findByMid(mid)
                .orElseThrow(() -> new IllegalArgumentException("Merchant with mid " + mid + " not found"));
        return merchant.getBalance();
    }
}
