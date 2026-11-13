package br.ufrn.dpb.orchestrator.payment;

/** decision: APPROVE, REVIEW ou DENY. score de 0 (seguro) a 100 (fraude). source: quem decidiu. */
public record RiskAssessment(String decision, int score, String reason, String source) {
}
