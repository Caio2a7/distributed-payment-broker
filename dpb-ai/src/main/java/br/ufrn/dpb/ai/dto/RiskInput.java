package br.ufrn.dpb.ai.dto;

public record RiskInput(String mid, String operation, String brand, long amount, int installments) {
}
