package br.ufrn.dpb.validation;

/** Resultado da validacao; cardNumber vem normalizado (so digitos). */
public record ValidationResult(boolean valid, String reason, String cardNumber, String brand) {

    static ValidationResult invalid(String reason) {
        return new ValidationResult(false, reason, null, null);
    }
}
