package br.ufrn.dpb.validation.dto;

public record ValidationResult(boolean valid, String reason, String cardNumber, String brand) {

    public static ValidationResult invalid(String reason) {
        return new ValidationResult(false, reason, null, null);
    }
}
