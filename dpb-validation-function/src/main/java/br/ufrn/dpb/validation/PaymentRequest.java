package br.ufrn.dpb.validation;

/** Corpo do POST /payments. Valores em centavos; operation PAYMENT ou REFUND. */
public record PaymentRequest(String mid, String operation, String cardNumber,
                             int expMonth, int expYear, long amount, long installments) {
}
