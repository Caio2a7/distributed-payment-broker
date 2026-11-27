package br.ufrn.dpb.authorizer.dto;

import br.ufrn.dpb.authorizer.model.Transaction;

public record PaymentResponseDTO(String fingerprint, Transaction.Status status, long liquidAmount) {
}
