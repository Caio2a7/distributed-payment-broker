package br.ufrn.dpb.authorizer.controller;

import br.ufrn.dpb.authorizer.dto.FeeQuoteDTO;
import br.ufrn.dpb.authorizer.model.CreditCard;
import br.ufrn.dpb.authorizer.service.PaymentService;
import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.PerRequest;
import br.ufrn.dpb.middleware.annotation.RemoteObject;

@RemoteObject(id = "fees")
@PerRequest
public class FeeController {
    private final PaymentService paymentService;

    public FeeController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @MethodMapping(method = MethodMapping.HttpMethod.GET, path = "quote")
    public FeeQuoteDTO quote(@Param(name = "cardNumber") String cardNumber,
                             @Param(name = "amount") long amount,
                             @Param(name = "installments") long installments) {
        if (amount <= 0 || installments < 1) {
            throw new IllegalArgumentException("amount must be > 0 and installments >= 1");
        }
        CreditCard.CreditCardBrand brand = CreditCard.CreditCardBrand.brandFromCardNumber(cardNumber);
        long fee = paymentService.calculateFee(brand, amount, installments);
        return new FeeQuoteDTO(brand, fee, amount - fee);
    }
}
