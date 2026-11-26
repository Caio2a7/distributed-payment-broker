package br.ufrn.dpb.ai.service;

import br.ufrn.dpb.ai.dto.RiskAssessment;
import br.ufrn.dpb.ai.dto.RiskInput;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RiskServiceTest {

    @Test
    void saidaInvalidaDaIaViraReview() {
        assertEquals("REVIEW", RiskService.sanitize(null).decision());
        assertEquals("REVIEW", RiskService.sanitize(new RiskService.LlmDecision("MAYBE", 10, "x")).decision());
        RiskAssessment ok = RiskService.sanitize(new RiskService.LlmDecision("deny", 150, "x"));
        assertEquals("DENY", ok.decision());
        assertEquals(100, ok.score());
    }

    @Test
    void decisaoSaiDoScore() {
        assertEquals("REVIEW", RiskService.sanitize(new RiskService.LlmDecision("APPROVE", 50, "x")).decision());
        assertEquals("APPROVE", RiskService.sanitize(new RiskService.LlmDecision("DENY", 15, "x")).decision());
    }

    @Test
    void regraAbaixoDoLimite() {
        assertEquals("APPROVE", RiskService.rules(new RiskInput("100202604812345", "PAYMENT", "VISA", 5000, 1)).decision());
        assertEquals("REVIEW", RiskService.rules(new RiskInput("100202604812345", "REFUND", "VISA", 5000, 12)).decision());
    }
}
