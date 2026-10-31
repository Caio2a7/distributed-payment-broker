package br.ufrn.dpb.ledger.model;

/** Lancamento do extrato. Instante em texto ISO-8601: o codec binario so conhece String, int, long, enum e record. */
public record StatementEntry(String at, String type, long amount, long balance) {
}
