package br.ufrn.dpb.ledger.service;

import br.ufrn.dpb.ledger.model.Merchant;
import br.ufrn.dpb.ledger.model.StatementEntry;
import br.ufrn.dpb.ledger.repository.MerchantRepository;

import java.util.List;
import java.util.logging.Logger;

public class LedgerService {
    private static final Logger LOGGER = Logger.getLogger(LedgerService.class.getName());
    private final MerchantRepository merchantRepository;

    public LedgerService(MerchantRepository merchantRepository) {
        this.merchantRepository = merchantRepository;
    }

    public long credit(String mid, long amount) {
        Merchant merchant = merchantRepository.findByMid(mid)
                .orElseThrow(() -> new IllegalArgumentException("Merchant with mid " + mid + " not found"));
        merchant.credit(amount);
        LOGGER.info(() -> "Credit applied: mid=" + mid + ", amount=" + amount + ", newBalance=" + merchant.getBalance());
        return merchant.getBalance();
    }

    public long refund(String mid, long amount) {
        Merchant merchant = merchantRepository.findByMid(mid)
                .orElseThrow(() -> new IllegalArgumentException("Merchant with mid " + mid + " not found"));
        merchant.refund(amount);
        LOGGER.info(() -> "Refund applied: mid=" + mid + ", amount=" + amount + ", newBalance=" + merchant.getBalance());
        return merchant.getBalance();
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
