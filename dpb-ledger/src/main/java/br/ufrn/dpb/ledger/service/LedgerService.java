package br.ufrn.dpb.ledger.service;

import br.ufrn.dpb.ledger.model.LedgerEvent;
import br.ufrn.dpb.ledger.model.Merchant;
import br.ufrn.dpb.ledger.model.StatementEntry;
import br.ufrn.dpb.ledger.repository.WriteAheadLog;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

public class LedgerService {
    private static final Logger LOGGER = Logger.getLogger(LedgerService.class.getName());
    private final WriteAheadLog log;
    private final Map<String, Merchant> merchants = new ConcurrentHashMap<>();
    // o ledger e o unico no com estado, entao e ele quem barra a mesma transacao vinda de authorizers diferentes
    private final Set<String> appliedFingerprints = ConcurrentHashMap.newKeySet();

    public LedgerService(WriteAheadLog log) {
        this.log = log;
        log.subscribe(this::apply);
    }

    public long credit(String mid, long amount, String fingerprint) {
        return move(LedgerEvent.Type.CREDIT, mid, amount, fingerprint);
    }

    public long refund(String mid, long amount, String fingerprint) {
        return move(LedgerEvent.Type.REFUND, mid, amount, fingerprint);
    }

    private long move(LedgerEvent.Type type, String mid, long amount, String fingerprint) {
        if (fingerprint == null || fingerprint.isBlank()) {
            throw new IllegalArgumentException("fingerprint is required");
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        long balance = log.update(() -> {
            Merchant merchant = merchant(mid);
            if (appliedFingerprints.contains(fingerprint)) {
                throw new IllegalArgumentException("Transaction with fingerprint " + fingerprint + " already processed");
            }
            if (type == LedgerEvent.Type.REFUND && amount > merchant.getBalance()) {
                throw new IllegalArgumentException("Refund cannot be debited because merchant has insufficient funds");
            }
            log.append(LedgerEvent.money(type, Instant.now().toString(), mid, amount, fingerprint));
            return merchant.getBalance();
        });
        LOGGER.info(() -> type + " applied: mid=" + mid + ", amount=" + amount + ", newBalance=" + balance);
        return balance;
    }

    // chamado no replay e depois de cada append, para os eventos de dinheiro e de aprovacao de lojista
    private void apply(LedgerEvent e) {
        switch (e.type()) {
            case CREDIT, REFUND -> {
                merchants.get(e.mid()).apply(e.type().name(), e.amount(), e.at());
                appliedFingerprints.add(e.fingerprint());
            }
            case MERCHANT_APPROVED -> merchants.put(e.mid(), new Merchant(e.mid(), e.tradingName(), e.cnpj()));
            case ACCOUNT_CREATED, MERCHANT_REJECTED -> { }
        }
    }

    public List<StatementEntry> getStatement(String mid, int limit) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("limit must be between 1 and 100");
        }
        return merchant(mid).getStatement(limit);
    }

    public long getBalance(String mid) {
        return merchant(mid).getBalance();
    }

    public int merchantCount() {
        return merchants.size();
    }

    private Merchant merchant(String mid) {
        Merchant merchant = mid == null ? null : merchants.get(mid);
        if (merchant == null) {
            throw new IllegalArgumentException("Merchant with mid " + mid + " not found");
        }
        return merchant;
    }
}
