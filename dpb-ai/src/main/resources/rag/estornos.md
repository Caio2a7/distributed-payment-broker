# Politica de estornos do DPB

Todos os valores estao em centavos de real (R$ 1,00 = 100 centavos).

- O estorno (operacao REFUND) devolve ao portador do cartao o valor de uma venda.
- O lojista perde o valor liquido do estorno: valor liquido = valor bruto - taxa, com a taxa calculada como em uma venda (politica de taxas).
- Novo saldo = saldo atual - valor liquido. Se o saldo atual for menor que o valor liquido, o estorno e recusado e nada e debitado.
- Exemplo: estorno de 10000 centavos (R$ 100) no Visa a vista. Taxa = 10000 x 2 / 100 = 200. Valor liquido = 9800. Com saldo de 5000, o estorno e recusado; com saldo de 20000, o novo saldo e 10200.
- O valor do estorno tem que ser maior que zero.
- O mesmo estorno (mesmo lojista, cartao, valor e parcelas) so pode ser feito uma vez; repetir e duplicado e e recusado. Estornar uma venda com o mesmo cartao e valor e permitido, porque venda e estorno sao operacoes diferentes.
- Estorno acima de 100000 centavos (R$ 1.000) passa pela analise antifraude: estorno sem saldo e DENY; estorno de valor parecido com uma venda recente ou lojista com muitos estornos aumentam o score e podem levar a REVIEW ou DENY.
