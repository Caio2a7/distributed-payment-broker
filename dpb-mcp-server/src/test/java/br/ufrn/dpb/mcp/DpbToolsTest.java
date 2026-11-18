package br.ufrn.dpb.mcp;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DpbToolsTest {
    /** Legado falso: devolve o cartao recebido na bandeira, para checar o mapeamento. */
    private final DpbTools tools = new DpbTools(new LegacyClient() {
        public long balance(String mid) {
            return 50003921;
        }

        public List<StatementEntry> statement(String mid, int limit) {
            return List.of(new StatementEntry("2026-12-04T18:00:00Z", "CREDIT", 3234, 50003921));
        }

        public FeeQuote quote(String cardNumber, long amount, long installments) {
            return new FeeQuote(cardNumber, 0, amount);
        }
    });

    @Test
    void validaArgumentosDoLlm() {
        assertEquals("R$\u00a0500.039,21", tools.saldo("100202604812345").reais());
        assertEquals("R$\u00a032,34", tools.extrato("100202604812345", 1).getFirst().reais());
        assertEquals("378282246310005", tools.cotarTaxa("amex", 1000, 1).brand());
        assertThrows(IllegalArgumentException.class, () -> tools.saldo("1; DROP"));
        assertThrows(IllegalArgumentException.class, () -> tools.extrato("100202604812345", 500));
        assertThrows(IllegalArgumentException.class, () -> tools.cotarTaxa("DINERS", 1000, 1));
        assertThrows(IllegalArgumentException.class, () -> tools.cotarTaxa("VISA", 1000, 13));
    }
}
