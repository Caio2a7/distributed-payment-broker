package br.ufrn.dpb.orchestrator.dto;

public record PaymentRequest(String mid, String operation, String cardNumber,
                             int expMonth, int expYear, long amount, long installments) {
    public PaymentRequest forMerchant(String merchantId) {
        return new PaymentRequest(merchantId, operation, cardNumber, expMonth, expYear, amount, installments);
    }
}
