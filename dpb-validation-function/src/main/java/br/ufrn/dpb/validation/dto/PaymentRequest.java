package br.ufrn.dpb.validation.dto;

public record PaymentRequest(String mid, String operation, String cardNumber,
                             int expMonth, int expYear, long amount, long installments) {
}
