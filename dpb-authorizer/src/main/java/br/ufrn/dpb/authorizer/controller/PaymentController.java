package br.ufrn.dpb.authorizer.controller;

import br.ufrn.dpb.authorizer.dto.PaymentResponseDTO;
import br.ufrn.dpb.authorizer.model.Transaction;
import br.ufrn.dpb.authorizer.service.PaymentService;
import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.RemoteObject;

/** Objeto remoto "payments": POOLED, o Invoker empresta uma instancia do pool por invocacao. */
@RemoteObject(id = "payments", lifecycle = RemoteObject.Lifecycle.POOLED, poolSize = 32)
public class PaymentController {
    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @MethodMapping(method = MethodMapping.HttpMethod.POST, path = "authorize")
    public PaymentResponseDTO authorize(@Param(name = "mid") String mid,
                                        @Param(name = "operation") Transaction.Operation operation,
                                        @Param(name = "cardNumber") String cardNumber,
                                        @Param(name = "expMonth") int expMonth,
                                        @Param(name = "expYear") int expYear,
                                        @Param(name = "amount") long amount,
                                        @Param(name = "installments") long installments) {
        Transaction t = paymentService.processPayment(mid, operation, cardNumber, expMonth, expYear, amount, installments);
        return new PaymentResponseDTO(t.getFingerprint(), t.getStatus(), t.getLiquidAmount());
    }
}
