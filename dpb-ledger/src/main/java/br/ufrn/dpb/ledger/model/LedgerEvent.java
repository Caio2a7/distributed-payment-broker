package br.ufrn.dpb.ledger.model;

// uma linha do Write-Ahead Log, campos que nao se aplicam ao tipo ficam nulos e o Gson nao os grava
public record LedgerEvent(Type type, String at, String mid, Long amount, String fingerprint,
                          String accountId, String email, String passwordHash, Account.Role role,
                          String tradingName, String cnpj, String reason) {
    public enum Type { CREDIT, REFUND, ACCOUNT_CREATED, MERCHANT_APPROVED, MERCHANT_REJECTED }

    public static LedgerEvent money(Type type, String at, String mid, long amount, String fingerprint) {
        return new LedgerEvent(type, at, mid, amount, fingerprint, null, null, null, null, null, null, null);
    }

    public static LedgerEvent accountCreated(String at, String accountId, String email, String passwordHash,
                                             Account.Role role, String tradingName, String cnpj) {
        return new LedgerEvent(Type.ACCOUNT_CREATED, at, null, null, null, accountId, email, passwordHash, role,
            tradingName, cnpj, null);
    }

    public static LedgerEvent approved(String at, String accountId, String mid, String tradingName, String cnpj) {
        return new LedgerEvent(Type.MERCHANT_APPROVED, at, mid, null, null, accountId, null, null, null, tradingName, cnpj, null);
    }

    public static LedgerEvent rejected(String at, String accountId, String reason) {
        return new LedgerEvent(Type.MERCHANT_REJECTED, at, null, null, null, accountId, null, null, null, null, null, reason);
    }
}
