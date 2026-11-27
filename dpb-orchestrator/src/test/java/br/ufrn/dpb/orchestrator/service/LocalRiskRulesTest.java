package br.ufrn.dpb.orchestrator.service;

import br.ufrn.dpb.orchestrator.dto.PaymentRequest;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LocalRiskRulesTest {
    private static PaymentRequest req(String card, int month, int year, long amount, long installments) {
        return new PaymentRequest("100202604812345", "PAYMENT", card, month, year, amount, installments);
    }

    @Test
    void regraLocalDeRisco() {
        assertEquals("APPROVE", LocalRiskRules.assess(req("4111111111111111", 12, 2026, 10_000, 1)).decision());
        assertEquals("REVIEW", LocalRiskRules.assess(req("4111111111111111", 12, 2026, 2_000_000, 1)).decision());
        assertEquals("DENY", LocalRiskRules.assess(req("4111111111111111", 12, 2026, 2_000_000, 12)).decision());
    }
}
