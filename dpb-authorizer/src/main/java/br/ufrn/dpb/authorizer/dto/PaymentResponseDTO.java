package br.ufrn.dpb.authorizer.dto;

import br.ufrn.dpb.authorizer.model.Transaction;

/** Resposta de payments/authorize: JSON no HTTP, campos na ordem do record no binario. */
public record PaymentResponseDTO(String fingerprint, Transaction.Status status, long liquidAmount) {
}
