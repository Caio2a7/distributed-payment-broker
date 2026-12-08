package br.ufrn.dpb.ledger.service;

import br.ufrn.dpb.ledger.model.Account;
import br.ufrn.dpb.ledger.repository.WriteAheadLog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LedgerServiceTest {
    @TempDir
    Path dir;

    private record Node(WriteAheadLog log, LedgerService ledger, AccountService accounts) {
    }

    private Node start() {
        WriteAheadLog log = new WriteAheadLog(dir.resolve("ledger.wal"));
        LedgerService ledger = new LedgerService(log);
        AccountService accounts = new AccountService(log, ledger::merchantCount);
        log.replay();
        return new Node(log, ledger, accounts);
    }

    private static String approvedMerchant(Node node, String email, String cnpj) {
        String id = node.accounts().registerMerchant(email, "hash", "Loja", cnpj).id();
        return node.accounts().approve(id).mid();
    }

    @Test
    void mesmaTransacaoSoMovimentaUmaVez() {
        Node node = start();
        String mid = approvedMerchant(node, "loja@dpb.dev", "11222333000181");
        assertEquals(100, node.ledger().credit(mid, 100, "fp1"));
        assertThrows(IllegalArgumentException.class, () -> node.ledger().credit(mid, 100, "fp1"));
        assertThrows(IllegalArgumentException.class, () -> node.ledger().refund(mid, 100, "fp1"));
        assertEquals(100, node.ledger().getBalance(mid));
    }

    @Test
    void operacaoRecusadaPodeSerTentadaDeNovo() {
        Node node = start();
        String mid = approvedMerchant(node, "loja@dpb.dev", "11222333000181");
        assertThrows(IllegalArgumentException.class, () -> node.ledger().refund(mid, 100, "fp2"));
        node.ledger().credit(mid, 150, "fp3");
        assertEquals(50, node.ledger().refund(mid, 100, "fp2"));
    }

    @Test
    void aprovacaoGeraMidEEstadoVoltaDepoisDeReiniciar() throws IOException {
        Node node = start();
        Account.AccountView pending = node.accounts().registerMerchant("Loja@DPB.dev", "hash", "Loja", "11222333000181");
        assertEquals(Account.Status.PENDING, pending.status());
        assertThrows(IllegalArgumentException.class, () -> node.accounts().registerMerchant("loja@dpb.dev", "h", "Outra", "99888777000166"));
        String mid = node.accounts().approve(pending.id()).mid();
        assertTrue(mid.matches("100\\d{4}00000001"));
        node.ledger().credit(mid, 500, "fp4");
        node.log().close();

        Node restarted = start();
        assertEquals(500, restarted.ledger().getBalance(mid));
        assertEquals(Account.Status.ACTIVE, restarted.accounts().credentials("loja@dpb.dev").status());
        assertThrows(IllegalArgumentException.class, () -> restarted.ledger().credit(mid, 500, "fp4"));
        assertThrows(IllegalArgumentException.class, () -> restarted.accounts().approve(pending.id()));
        restarted.log().close();
    }

    @Test
    void linhaIncompletaNoFimEDescartada() throws IOException {
        Node node = start();
        String mid = approvedMerchant(node, "loja@dpb.dev", "11222333000181");
        node.ledger().credit(mid, 300, "fp5");
        node.log().close();
        Files.writeString(dir.resolve("ledger.wal"), "{\"type\":\"CREDIT\",\"mid\":\"" + mid, StandardOpenOption.APPEND);

        Node restarted = start();
        assertEquals(300, restarted.ledger().getBalance(mid));
        restarted.ledger().credit(mid, 200, "fp6");
        restarted.log().close();
        assertEquals(500, start().ledger().getBalance(mid));
    }
}
