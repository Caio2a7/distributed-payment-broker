package br.ufrn.dpb.orchestrator.dto;

public record PaymentResponse(String status, String fingerprint, Long liquidAmount,
                              RiskAssessment risk, String reason) {
}
