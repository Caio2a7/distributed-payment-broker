package br.ufrn.dpb.authorizer.service;

import br.ufrn.dpb.authorizer.client.LedgerClient;
import br.ufrn.dpb.authorizer.client.StatementClient;
import br.ufrn.dpb.authorizer.model.CreditCard;
import br.ufrn.dpb.authorizer.model.Transaction;
import br.ufrn.dpb.authorizer.repository.InMemoryTransactionRepository;
import br.ufrn.dpb.middleware.protocol.RemotingException;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PaymentServiceTest {
    private static final String MID = "100202600000001";
    private static final String VISA = "4111111111111111";

    // ledger falso com a mesma regra do real: cada fingerprint movimenta uma vez so
    private static final class FakeLedger implements LedgerClient {
        final Set<String> applied = new HashSet<>();
        int calls;
        boolean loseNextReply;

        @Override
        public long credit(String mid, long amount, String fingerprint) {
            calls++;
            if (!applied.add(fingerprint)) {
                throw new RemotingException(RemotingException.Kind.APPLICATION, "Transaction with fingerprint " + fingerprint + " already processed");
            }
            if (loseNextReply) {
                loseNextReply = false;
                throw new RemotingException(RemotingException.Kind.UNAVAILABLE, "Timeout waiting for remote response");
            }
            return amount;
        }

        @Override
        public long refund(String mid, long amount, String fingerprint) {
            throw new RemotingException(RemotingException.Kind.APPLICATION, "Refund cannot be debited because merchant has insufficient funds");
        }
    }

    private final FakeLedger ledger = new FakeLedger();
    private final StatementClient statement = (mid, entry) -> { };
    private final PaymentService service = new PaymentService(new InMemoryTransactionRepository(), "segredo", ledger, statement);

    private Transaction pay(String key, long amount) {
        return service.processPayment(MID, Transaction.Operation.PAYMENT, key, VISA, 12, 2030, amount, 1);
    }

    @Test
    void repeticaoDevolveARespostaOriginalSemCobrarDeNovo() {
        Transaction first = pay("pedido-0001", 3300);
        assertSame(first, pay("pedido-0001", 3300));
        assertEquals(Transaction.Status.COMPLETED, first.getStatus());
        assertEquals(1, ledger.calls);
    }

    @Test
    void duasComprasIguaisComChavesDiferentesSaoDuasVendas() {
        Transaction a = pay("cafe-0001", 3300);
        Transaction b = pay("cafe-0002", 3300);
        assertNotEquals(a.getFingerprint(), b.getFingerprint());
        assertEquals(Transaction.Status.COMPLETED, b.getStatus());
    }

    @Test
    void mesmaChaveComOutroPedidoERecusada() {
        pay("pedido-0002", 3300);
        assertThrows(IllegalArgumentException.class, () -> pay("pedido-0002", 9900));
    }

    @Test
    void respostaPerdidaDoLedgerViraCompletedNaRepeticao() {
        ledger.loseNextReply = true;
        assertEquals(Transaction.Status.FAILED, pay("pedido-0003", 3300).getStatus());
        assertEquals(Transaction.Status.COMPLETED, pay("pedido-0003", 3300).getStatus());
        assertEquals(1, ledger.applied.size());
    }

    @Test
    void recusaDoLedgerFicaRejectedEChaveInvalidaNemChegaNele() {
        Transaction refund = service.processPayment(MID, Transaction.Operation.REFUND, "estorno-01", VISA, 12, 2030, 3300, 1);
        assertEquals(Transaction.Status.REJECTED, refund.getStatus());
        assertThrows(IllegalArgumentException.class, () -> pay("curta", 3300));
        assertEquals(0, ledger.calls);
    }

    @Test
    void taxaSomaUmPontoPorParcelaExtra() {
        assertEquals(600, service.calculateFee(CreditCard.CreditCardBrand.AMEX, 10_000, 3));
        assertEquals(200, service.calculateFee(CreditCard.CreditCardBrand.VISA, 10_000, 1));
    }
}
