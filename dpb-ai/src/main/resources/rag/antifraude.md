# Regras antifraude e de recusa do DPB

Todos os valores estao em centavos de real (R$ 1,00 = 100 centavos).

## Recusas antes do risco

O pagamento e recusado antes do risco quando:
- o cartao falha no algoritmo de Luhn (dobra um digito sim, outro nao, a partir do penultimo; a soma tem que ser multipla de 10), esta vencido ou a bandeira nao e Visa, Mastercard, Elo, Amex ou Hipercard;
- o valor passa do limite por transacao, padrao de 5000000 centavos (R$ 50.000);
- e duplicado: mesma operacao, lojista, cartao, valor e parcelas de um pagamento ja processado.

## Como calcular o score acima do limite da IA

Acima de 100000 centavos (R$ 1.000), use sempre esta formula:

1. Comece com score = 10.
2. Chame a ferramenta extrato com limite 10 e calcule a media dos valores dos lancamentos CREDIT. Se nao houver nenhum CREDIT, use 200000 centavos (R$ 2.000) como media.
3. Calcule a razao r = valor do pagamento / media e some:
   - r ate 1: +0;
   - r de 1 ate 3: +5;
   - r de 3 ate 10: +20;
   - r acima de 10: +40 (por isso nunca e APPROVE).
4. Parcelamento longo em valor alto: mais de 6 parcelas e valor acima de 500000 centavos (R$ 5.000): +10.
5. Estorno (operacao REFUND):
   - chame a ferramenta saldo; se o saldo for menor que o valor do estorno, a decisao e DENY com score 90, sem somar mais nada;
   - estorno logo apos a venda: valor com diferenca de ate 5% para um dos 3 CREDIT mais recentes do extrato: +30;
   - estornos frequentes: se os REFUND ja forem mais de 30% dos lancamentos do extrato: +20.
6. Limite o score a 100.

Exemplo: media de 12500, venda de 900000 em 12 parcelas. r = 72 (+40), parcelado acima de R$ 5.000 (+10). Score = 60, REVIEW.

## Decisao pelo score

- abaixo de 40: APPROVE, o legado autoriza e credita o lojista.
- de 40 a 69: REVIEW, a IA nao teve certeza e o pagamento nao e autorizado.
- 70 ou mais: DENY, fraude provavel, pagamento recusado.

## Regras fixas abaixo do limite da IA

Ate R$ 1.000 nao ha IA: score = 10, +20 com mais de 6 parcelas, +20 se for estorno, mesmas faixas.

Com o servico de risco fora, o orchestrator usa: score = 10, +40 acima de R$ 10.000, +20 com mais de 6 parcelas, +30 para estorno acima de R$ 5.000, mesmas faixas.
