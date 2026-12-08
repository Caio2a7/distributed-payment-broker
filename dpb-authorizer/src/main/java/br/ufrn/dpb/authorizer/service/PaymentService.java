package br.ufrn.dpb.authorizer.service;

import br.ufrn.dpb.authorizer.client.LedgerClient;
import br.ufrn.dpb.authorizer.client.StatementClient;
import br.ufrn.dpb.authorizer.model.CreditCard;
import br.ufrn.dpb.authorizer.model.Transaction;
import br.ufrn.dpb.authorizer.repository.TransactionRepository;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

// Idempotent Receiver (Joshi): a mesma chave devolve a mesma resposta, e so falha de infraestrutura libera nova tentativa
public class PaymentService {
    private static final Logger LOGGER = Logger.getLogger(PaymentService.class.getName());
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_-]{8,64}");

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

    // a chave vem do cliente e vale por lojista: duas compras iguais com chaves diferentes sao duas vendas
    public String calculateFingerprint(String mid, String idempotencyKey) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(this.keySpec);
            return HexFormat.of().formatHex(mac.doFinal((mid + ":" + idempotencyKey).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Error to calculate transaction fingerprint", e);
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

    public Transaction processPayment(String mid, Transaction.Operation operation, String idempotencyKey, String cardNumber,
                                      int expMonth, int expYear, long grossAmount, long installments) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw new IllegalArgumentException("idempotencyKey must have 8 to 64 letters, digits, '_' or '-'");
        }
        CreditCard creditCard = new CreditCard(cardNumber, expMonth, expYear);
        String fingerprint = calculateFingerprint(mid, idempotencyKey);
        long feeAmount = calculateFee(creditCard.getBrand(), grossAmount, installments);
        Transaction transaction = new Transaction(fingerprint, operation, mid, creditCard, grossAmount, feeAmount,
            grossAmount - feeAmount, installments);

        if (!transactionRepository.saveIfAbsent(transaction)) {
            // repeticao: devolve o que ja foi decidido, ou PENDING se a primeira tentativa ainda esta no ledger
            Transaction stored = transactionRepository.findByFingerprint(fingerprint)
                .orElseThrow(() -> new RemotingException(RemotingException.Kind.UNAVAILABLE, "Retry in progress, try again"));
            if (!stored.sameRequest(transaction)) {
                throw new IllegalArgumentException("idempotencyKey already used for a different payment");
            }
            return stored;
        }

        try {
            if (operation == Transaction.Operation.PAYMENT) {
                ledger.credit(mid, transaction.getLiquidAmount(), fingerprint);
            } else {
                ledger.refund(mid, transaction.getLiquidAmount(), fingerprint);
            }
            transaction.setStatus(Transaction.Status.COMPLETED);
        } catch (RemotingException e) {
            if (e.kind() == RemotingException.Kind.APPLICATION && e.getMessage().endsWith("already processed")) {
                // outro authorizer, ou uma tentativa cuja resposta se perdeu, ja aplicou no ledger: o dinheiro entrou
                transaction.setStatus(Transaction.Status.COMPLETED);
            } else if (e.kind() == RemotingException.Kind.APPLICATION) {
                transaction.setStatus(Transaction.Status.REJECTED);
            } else {
                // sem resposta do ledger nao da para saber se aplicou: libera a chave e a repeticao pergunta de novo
                transaction.setStatus(Transaction.Status.FAILED);
                transactionRepository.remove(fingerprint);
            }
            LOGGER.warning(() -> "Ledger " + e.kind() + " for " + fingerprint + ": " + e.getMessage());
        }

        statement.record(mid, operation + " " + fingerprint.substring(0, 12) + " liquid=" + transaction.getLiquidAmount()
            + " status=" + transaction.getStatus());
        return transaction;
    }
}
