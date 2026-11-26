package br.ufrn.dpb.ledger.service;

import br.ufrn.dpb.ledger.model.Merchant;
import br.ufrn.dpb.ledger.repository.InMemoryMerchantRepository;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LedgerServiceTest {
    private static final String MID = "100202604812345";

    private LedgerService ledger(long balance) {
        InMemoryMerchantRepository repository = new InMemoryMerchantRepository();
        repository.save(new Merchant(MID, "Loja", "77388007000157", balance));
        return new LedgerService(repository);
    }

    @Test
    void mesmaTransacaoSoMovimentaUmaVez() {
        LedgerService ledger = ledger(1000);
        assertEquals(1100, ledger.credit(MID, 100, "fp1"));
        assertThrows(IllegalArgumentException.class, () -> ledger.credit(MID, 100, "fp1"));
        assertThrows(IllegalArgumentException.class, () -> ledger.refund(MID, 100, "fp1"));
        assertEquals(1100, ledger.getBalance(MID));
    }

    @Test
    void operacaoRecusadaPodeSerTentadaDeNovo() {
        LedgerService ledger = ledger(50);
        assertThrows(IllegalArgumentException.class, () -> ledger.refund(MID, 100, "fp2"));
        ledger.credit(MID, 100, "fp3");
        assertEquals(50, ledger.refund(MID, 100, "fp2"));
    }
}
