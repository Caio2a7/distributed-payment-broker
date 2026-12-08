package br.ufrn.dpb.ledger.model;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

// estado derivado do log: so muda pelo apply do LedgerService, as regras sao checadas antes de gravar o evento
public class Merchant {
    private static final int MAX_STATEMENT = 100;

    private final String mid;
    private final String tradingName;
    private final String cnpj;
    private long balance;
    private final Deque<StatementEntry> statement = new ArrayDeque<>();

    public Merchant(String mid, String tradingName, String cnpj) {
        this.mid = mid;
        this.tradingName = tradingName;
        this.cnpj = cnpj;
    }

    public synchronized void apply(String type, long amount, String at) {
        balance += type.equals("CREDIT") ? amount : -amount;
        if (statement.size() == MAX_STATEMENT) {
            statement.removeFirst();
        }
        statement.addLast(new StatementEntry(at, type, amount, balance));
    }

    public synchronized List<StatementEntry> getStatement(int limit) {
        return statement.reversed().stream().limit(limit).toList();
    }

    public synchronized long getBalance() { return balance; }
    public String getMid() { return mid; }
    public String getTradingName() { return tradingName; }
    public String getCnpj() { return cnpj; }
}
