package br.ufrn.dpb.orchestrator.service;

import br.ufrn.dpb.orchestrator.dto.PaymentRequest;
import br.ufrn.dpb.orchestrator.dto.RiskAssessment;
public final class LocalRiskRules {

    private LocalRiskRules() {
    }

    public static RiskAssessment assess(PaymentRequest r) {
        int score = 10;
        if (r.amount() > 1_000_000) {
            score += 40;
        }
        if (r.installments() > 6) {
            score += 20;
        }
        if ("REFUND".equals(r.operation()) && r.amount() > 500_000) {
            score += 30;
        }
        String decision = score >= 70 ? "DENY" : score >= 40 ? "REVIEW" : "APPROVE";
        return new RiskAssessment(decision, score, "regra local", "local");
    }
}
