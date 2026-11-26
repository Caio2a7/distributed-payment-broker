# Regras antifraude e de recusa do DPB

Um pagamento e recusado antes do risco quando:
- o cartao falha na verificacao de Luhn, esta vencido ou a bandeira nao e aceita (Visa, Mastercard, Elo, Amex, Hipercard);
- o valor passa do limite por transacao (padrao de R$ 50.000);
- o mesmo pagamento (mesma operacao, lojista, cartao, valor e parcelas) ja foi processado: pagamento duplicado.

Analise de risco:
- Abaixo do limite da IA (padrao de R$ 1.000) a decisao e por regras fixas: mais de 6 parcelas e estornos aumentam o score.
- Acima do limite, a IA compara o pagamento com o historico do lojista.
- Sinais de fraude: valor muito acima das vendas habituais do lojista, muitas parcelas em valor alto, estorno logo apos a venda,
  estorno sem saldo para cobrir.
- Decisoes: APPROVE segue para autorizacao; REVIEW fica retido para analise manual; DENY e recusado.
- Se o servico de risco estiver fora, o orchestrator usa uma regra local conservadora e o pagamento nao para.
