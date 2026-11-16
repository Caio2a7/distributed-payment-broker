package br.ufrn.dpb.ai;

/** decision: APPROVE, REVIEW ou DENY; score de 0 (seguro) a 100 (fraude); source: rules ou llm. */
public record RiskAssessment(String decision, int score, String reason, String source) {
}
