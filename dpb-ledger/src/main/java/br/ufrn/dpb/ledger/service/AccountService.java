package br.ufrn.dpb.ledger.service;

import br.ufrn.dpb.ledger.model.Account;
import br.ufrn.dpb.ledger.model.LedgerEvent;
import br.ufrn.dpb.ledger.repository.WriteAheadLog;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.time.Instant;
import java.time.Year;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;
import java.util.regex.Pattern;

// cadastro de lojistas e equipe: o ledger guarda o hash da senha, quem gera e confere o hash e o orchestrator
public class AccountService {
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]+");
    private static final Pattern CNPJ = Pattern.compile("\\d{14}");
    private static final ZoneId BRASIL = ZoneId.of("America/Sao_Paulo");

    private final WriteAheadLog log;
    private final IntSupplier merchantCount;
    private final Map<String, Account> byId = new ConcurrentHashMap<>();
    private final Map<String, String> idByEmail = new ConcurrentHashMap<>();

    public AccountService(WriteAheadLog log, IntSupplier merchantCount) {
        this.log = log;
        this.merchantCount = merchantCount;
        log.subscribe(this::apply);
    }

    public Account.AccountView registerMerchant(String email, String passwordHash, String tradingName, String cnpj) {
        String name = tradingName == null ? "" : tradingName.strip();
        if (name.isEmpty() || name.length() > 100) {
            throw new IllegalArgumentException("tradingName must have 1 to 100 characters");
        }
        if (cnpj == null || !CNPJ.matcher(cnpj).matches()) {
            throw new IllegalArgumentException("cnpj must have 14 digits");
        }
        return create(email, passwordHash, Account.Role.MERCHANT, name, cnpj);
    }

    public Account.AccountView createStaff(String email, String passwordHash, Account.Role role) {
        if (role == null || role == Account.Role.MERCHANT) {
            throw new IllegalArgumentException("staff role must be SUPPORT or ADMIN");
        }
        return create(email, passwordHash, role, null, null);
    }

    private Account.AccountView create(String email, String passwordHash, Account.Role role, String tradingName, String cnpj) {
        String normalized = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() > 254 || !EMAIL.matcher(normalized).matches()) {
            throw new IllegalArgumentException("invalid email");
        }
        if (passwordHash == null || passwordHash.isBlank()) {
            throw new IllegalArgumentException("passwordHash is required");
        }
        String id = log.update(() -> {
            if (idByEmail.containsKey(normalized)) {
                throw new IllegalArgumentException("email already registered");
            }
            if (cnpj != null && byId.values().stream().anyMatch(a -> cnpj.equals(a.cnpj()) && a.status() != Account.Status.REJECTED)) {
                throw new IllegalArgumentException("cnpj already registered");
            }
            String newId = UUID.randomUUID().toString();
            log.append(LedgerEvent.accountCreated(Instant.now().toString(), newId, normalized, passwordHash, role, tradingName, cnpj));
            return newId;
        });
        return byId.get(id).view();
    }

    public Account credentials(String email) {
        String id = email == null ? null : idByEmail.get(email.strip().toLowerCase(Locale.ROOT));
        if (id == null) {
            throw new RemotingException(RemotingException.Kind.NOT_FOUND, "account not found");
        }
        return byId.get(id);
    }

    public List<Account.AccountView> list(Account.Status status) {
        return byId.values().stream()
            .filter(a -> a.role() == Account.Role.MERCHANT && (status == null || a.status() == status))
            .sorted(Comparator.comparing(Account::createdAt))
            .map(Account::view)
            .toList();
    }

    public Account.AccountView approve(String accountId) {
        return log.update(() -> {
            Account account = pending(accountId);
            // mid de 15 digitos: 100, o ano e um sequencial, deterministico porque vai gravado no evento
            String mid = "100" + Year.now(BRASIL) + "%08d".formatted(merchantCount.getAsInt() + 1);
            log.append(LedgerEvent.approved(Instant.now().toString(), accountId, mid, account.tradingName(), account.cnpj()));
            return byId.get(accountId).view();
        });
    }

    public Account.AccountView reject(String accountId, String reason) {
        String why = reason == null ? "" : reason.strip();
        if (why.isEmpty() || why.length() > 200) {
            throw new IllegalArgumentException("reason must have 1 to 200 characters");
        }
        return log.update(() -> {
            pending(accountId);
            log.append(LedgerEvent.rejected(Instant.now().toString(), accountId, why));
            return byId.get(accountId).view();
        });
    }

    private Account pending(String accountId) {
        Account account = accountId == null ? null : byId.get(accountId);
        if (account == null || account.role() != Account.Role.MERCHANT) {
            throw new RemotingException(RemotingException.Kind.NOT_FOUND, "merchant application not found");
        }
        if (account.status() != Account.Status.PENDING) {
            throw new IllegalArgumentException("application already " + account.status());
        }
        return account;
    }

    private void apply(LedgerEvent e) {
        switch (e.type()) {
            case ACCOUNT_CREATED -> {
                Account.Status status = e.role() == Account.Role.MERCHANT ? Account.Status.PENDING : Account.Status.ACTIVE;
                byId.put(e.accountId(), new Account(e.accountId(), e.email(), e.passwordHash(), e.role(), status,
                    e.tradingName(), e.cnpj(), null, e.at(), null));
                idByEmail.put(e.email(), e.accountId());
            }
            case MERCHANT_APPROVED -> byId.computeIfPresent(e.accountId(), (k, a) -> a.withDecision(Account.Status.ACTIVE, e.mid(), null));
            case MERCHANT_REJECTED -> byId.computeIfPresent(e.accountId(), (k, a) -> a.withDecision(Account.Status.REJECTED, null, e.reason()));
            case CREDIT, REFUND -> { }
        }
    }
}
