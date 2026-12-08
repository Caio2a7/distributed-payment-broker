package br.ufrn.dpb.ledger.model;

// conta de acesso: lojista se cadastra PENDING e vira ACTIVE com mid quando o ADMIN aprova, staff nasce ACTIVE
public record Account(String id, String email, String passwordHash, Role role, Status status,
                      String tradingName, String cnpj, String mid, String createdAt, String reason) {
    public enum Role { MERCHANT, SUPPORT, ADMIN }

    public enum Status { PENDING, ACTIVE, REJECTED }

    public Account withDecision(Status status, String mid, String reason) {
        return new Account(id, email, passwordHash, role, status, tradingName, cnpj, mid, createdAt, reason);
    }

    // o hash da senha so sai do ledger pela operacao credentials, usada no login
    public AccountView view() {
        return new AccountView(id, email, role, status, tradingName, cnpj, mid, createdAt, reason);
    }

    public record AccountView(String id, String email, Role role, Status status, String tradingName,
                              String cnpj, String mid, String createdAt, String reason) {
    }
}
