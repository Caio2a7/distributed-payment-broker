package br.ufrn.dpb.validation.service;

import br.ufrn.dpb.validation.dto.PaymentRequest;
import br.ufrn.dpb.validation.dto.ValidationResult;

import org.junit.jupiter.api.Test;

import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentValidatorTest {
    private static final YearMonth NOW = YearMonth.of(2026, 12);

    private static PaymentRequest req(String card, int month, int year, long amount, long installments) {
        return new PaymentRequest("100202604812345", "PAYMENT", card, month, year, amount, installments);
    }

    @Test
    void aceitaVisaValidoENormalizaONumero() {
        ValidationResult r = PaymentValidator.validate(req("4111 1111-1111 1111", 12, 2026, 10_000, 3), NOW);
        assertTrue(r.valid());
        assertEquals("4111111111111111", r.cardNumber());
        assertEquals("VISA", r.brand());
    }

    @Test
    void recusaLuhnValidadeValorEParcelas() {
        assertFalse(PaymentValidator.validate(req("4111111111111112", 12, 2026, 10_000, 1), NOW).valid());
        assertFalse(PaymentValidator.validate(req("4111111111111111", 11, 2026, 10_000, 1), NOW).valid());
        assertFalse(PaymentValidator.validate(req("4111111111111111", 12, 2026, 0, 1), NOW).valid());
        assertFalse(PaymentValidator.validate(req("4111111111111111", 12, 2026, 10_000, 13), NOW).valid());
    }

    @Test
    void recusaAnoAbsurdoSemLancarExcecao() {
        assertFalse(PaymentValidator.validate(req("4111111111111111", 1, 2_000_000_000, 10_000, 1), NOW).valid());
        assertFalse(PaymentValidator.validate(req("4111111111111111", 1, 2047, 10_000, 1), NOW).valid());
        assertTrue(PaymentValidator.validate(req("4111111111111111", 1, 2046, 10_000, 1), NOW).valid());
    }
}
