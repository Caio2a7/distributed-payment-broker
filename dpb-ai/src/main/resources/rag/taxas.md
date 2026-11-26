# Politica de taxas (MDR) do DPB

Todos os valores estao em centavos de real (R$ 1,00 = 100 centavos).

A taxa (MDR) e um percentual sobre o valor bruto da venda, descontado antes do credito ao lojista.

Percentual base por bandeira, a vista:
- Visa e Mastercard: 2%.
- Elo e Hipercard: 3%.
- Amex: 4%.

Formula:
- percentual = base da bandeira + (parcelas - 1). Cada parcela alem da primeira soma 1 ponto percentual.
- taxa = valor bruto x percentual / 100, arredondada para baixo no centavo.
- valor liquido = valor bruto - taxa. E o que entra no saldo do lojista.
- O parcelamento vai de 1 a 12 parcelas, entao o percentual maximo e 15% (Amex em 12 parcelas).

Exemplos:
- Visa, 10000 centavos (R$ 100) em 3 parcelas: 2 + 2 = 4%. Taxa = 400. Liquido = 9600.
- Elo, 50000 centavos (R$ 500) em 6 parcelas: 3 + 5 = 8%. Taxa = 4000. Liquido = 46000.
- Amex, 100000 centavos (R$ 1.000) em 12 parcelas: 4 + 11 = 15%. Taxa = 15000. Liquido = 85000.

A bandeira sai do numero do cartao:
- Elo: comeca com 4011, 438935, 4576, 504175, 5067, 5090, 627780, 636297, 636368 ou 6500. E verificada antes da Visa.
- Visa: comeca com 4 e tem 16 digitos.
- Mastercard: comeca com 51 a 55 ou 2221 a 2720 e tem 16 digitos.
- Amex: comeca com 34 ou 37 e tem 15 digitos.
- Hipercard: comeca com 606282 ou 3841.

A cotacao exata de uma venda pode ser feita a qualquer momento, sem custo, pela ferramenta cotar_taxa.
