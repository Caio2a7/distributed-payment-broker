package br.ufrn.dpb.validation.service;

import br.ufrn.dpb.validation.dto.PaymentRequest;
import br.ufrn.dpb.validation.dto.ValidationResult;

import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public final class PaymentValidator {
    // ordem importa: ELO antes de VISA, porque alguns BINs ELO comecam com 4
    private static final Map<String, String> BRANDS = new LinkedHashMap<>();
    static {
        BRANDS.put("ELO", "^(4011|438935|4576|504175|5067|5090|627780|636297|636368|6500)[0-9]{10,12}$");
        BRANDS.put("VISA", "^4[0-9]{15}$");
        BRANDS.put("MASTERCARD", "^(5[1-5][0-9]{14}|2(22[1-9]|2[3-9][0-9]|[3-6][0-9]{2}|7[01][0-9]|720)[0-9]{12})$");
        BRANDS.put("AMEX", "^3[47][0-9]{13}$");
        BRANDS.put("HIPERCARD", "^(606282[0-9]{10}|3841[0-9]{12})$");
    }
    private static final Set<String> OPERATIONS = Set.of("PAYMENT", "REFUND");

    private PaymentValidator() {
    }

    public static ValidationResult validate(PaymentRequest r, YearMonth now) {
        if (r.mid() == null || !r.mid().matches("\\d{15}")) {
            return ValidationResult.invalid("mid deve ter 15 digitos");
        }
        if (r.operation() == null || !OPERATIONS.contains(r.operation())) {
            return ValidationResult.invalid("operation deve ser PAYMENT ou REFUND");
        }
        String card = r.cardNumber() == null ? "" : r.cardNumber().replaceAll("[ -]", "");
        if (!card.matches("\\d{13,19}") || !luhn(card)) {
            return ValidationResult.invalid("numero de cartao invalido");
        }
        String brand = BRANDS.entrySet().stream()
            .filter(e -> card.matches(e.getValue()))
            .map(Map.Entry::getKey)
            .findFirst().orElse(null);
        if (brand == null) {
            return ValidationResult.invalid("bandeira nao suportada");
        }
        // ano fora da faixa antes do YearMonth.of, que lanca excecao acima de 999999999
        if (r.expMonth() < 1 || r.expMonth() > 12 || r.expYear() < now.getYear() || r.expYear() > now.getYear() + 20
            || YearMonth.of(r.expYear(), r.expMonth()).isBefore(now)) {
            return ValidationResult.invalid("cartao vencido ou validade invalida");
        }
        if (r.amount() <= 0) {
            return ValidationResult.invalid("valor deve ser positivo");
        }
        if (r.installments() < 1 || r.installments() > 12) {
            return ValidationResult.invalid("parcelas devem ir de 1 a 12");
        }
        return new ValidationResult(true, null, card, brand);
    }

    static boolean luhn(String digits) {
        int sum = 0;
        boolean dbl = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (dbl) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            dbl = !dbl;
        }
        return sum % 10 == 0;
    }
}
