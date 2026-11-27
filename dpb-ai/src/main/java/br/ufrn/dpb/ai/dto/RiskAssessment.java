package br.ufrn.dpb.ai.dto;

public record RiskAssessment(String decision, int score, String reason, String source) {
}
