package br.ufrn.dpb.authorizer.service;

import br.ufrn.dpb.authorizer.client.LedgerClient;
import br.ufrn.dpb.authorizer.client.StatementClient;
import br.ufrn.dpb.authorizer.model.CreditCard;
import br.ufrn.dpb.authorizer.model.Transaction;
import br.ufrn.dpb.authorizer.repository.TransactionRepository;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.logging.Logger;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public class PaymentService {
    private static final Logger LOGGER = Logger.getLogger(PaymentService.class.getName());
    private final TransactionRepository transactionRepository;
    private final SecretKeySpec keySpec;
    private final LedgerClient ledger;
    private final StatementClient statement;

    public PaymentService(TransactionRepository transactionRepository, String secret, LedgerClient ledger, StatementClient statement) {
        this.transactionRepository = transactionRepository;
        this.keySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.ledger = ledger;
        this.statement = statement;
    }

    public String calculateFingerprint(String mid, Transaction.Operation operation, String cardNumber, long amount, long installments) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(this.keySpec);
            // a operacao entra na chave: estorno de uma venda tem o mesmo cartao e valor, mas nao e duplicata
            byte[] hash = mac.doFinal((mid + ":" + operation + ":" + cardNumber + ":" + amount + ":" + installments).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new RuntimeException("Error to calculate transaction fingerprint: ", e);
        }
    }

    public long calculateFee(CreditCard.CreditCardBrand brand, long grossAmount, long installments) {
        long basePercentage = switch (brand) {
            case VISA, MASTERCARD -> 2;
            case ELO, HIPERCARD -> 3;
            case AMEX -> 4;
        };
        long totalPercentage = basePercentage + (installments > 1 ? (installments - 1) : 0);
        return grossAmount * totalPercentage / 100;
    }

    public Transaction processPayment(String mid, Transaction.Operation operation, String cardNumber, int expMonth, int expYear, long grossAmount, long installments) {
        CreditCard creditCard = new CreditCard(cardNumber, expMonth, expYear);
        String fingerprint = calculateFingerprint(mid, operation, cardNumber, grossAmount, installments);
        long feeAmount = calculateFee(creditCard.getBrand(), grossAmount, installments);
        long liquidAmount = grossAmount - feeAmount;

        Transaction transaction = new Transaction(fingerprint, operation, mid, creditCard, grossAmount, feeAmount, liquidAmount, installments);
        if (!transactionRepository.saveIfAbsent(transaction)) {
            throw new IllegalArgumentException("Transaction with fingerprint " + fingerprint + " already processed");
        }

        try {
            if (operation == Transaction.Operation.PAYMENT) {
                ledger.credit(mid, liquidAmount, fingerprint);
            } else {
                ledger.refund(mid, liquidAmount, fingerprint);
            }
            transaction.setStatus(Transaction.Status.COMPLETED);
        } catch (RemotingException e) {
            if (e.kind() == RemotingException.Kind.APPLICATION && e.getMessage().endsWith("already processed")) {
                // outro authorizer ja processou essa transacao: responde igual ao duplicado local
                throw e;
            }
            transaction.setStatus(e.kind() == RemotingException.Kind.APPLICATION
                ? Transaction.Status.REJECTED : Transaction.Status.FAILED);
            LOGGER.warning(() -> "Ledger " + e.kind() + " for " + fingerprint + ": " + e.getMessage());
        } finally {
            transactionRepository.save(transaction);
        }

        statement.record(mid, operation + " " + fingerprint.substring(0, 12) + " liquid=" + liquidAmount + " status=" + transaction.getStatus());
        return transaction;
    }
}
