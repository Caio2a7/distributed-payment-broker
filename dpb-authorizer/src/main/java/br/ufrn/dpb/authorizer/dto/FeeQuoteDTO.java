package br.ufrn.dpb.authorizer.dto;

import br.ufrn.dpb.authorizer.model.CreditCard;

public record FeeQuoteDTO(CreditCard.CreditCardBrand brand, long feeAmount, long liquidAmount) {
}
