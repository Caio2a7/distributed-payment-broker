package br.ufrn.dpb.orchestrator.dto;

public record RiskAssessment(String decision, int score, String reason, String source) {
}
