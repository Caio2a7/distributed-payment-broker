package br.ufrn.dpb.orchestrator.payment;

/**
 * status: o do legado (COMPLETED, REJECTED, FAILED...) ou, antes dele,
 * INVALID (validacao), DENIED ou REVIEW (analise de risco).
 */
public record PaymentResponse(String status, String fingerprint, Long liquidAmount,
                              RiskAssessment risk, String reason) {
}
