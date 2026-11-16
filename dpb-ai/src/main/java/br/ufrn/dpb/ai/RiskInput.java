package br.ufrn.dpb.ai;

/** Pagamento ja validado pelo orchestrator. amount em centavos. */
public record RiskInput(String mid, String operation, String brand, long amount, int installments) {
}
