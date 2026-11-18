package br.ufrn.dpb.mcp;

import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;

import java.util.List;

/** Consultas do plug-in HTTP do dpb-gateway legado (GET /{objectId}/{operacao}?parametros). */
public interface LegacyClient {
    @GetExchange("/ledger/balance")
    long balance(@RequestParam String mid);

    @GetExchange("/ledger/statement")
    List<StatementEntry> statement(@RequestParam String mid, @RequestParam int limit);

    @GetExchange("/fees/quote")
    FeeQuote quote(@RequestParam String cardNumber, @RequestParam long amount, @RequestParam long installments);

    record StatementEntry(String at, String type, long amount, long balance) {
    }

    record FeeQuote(String brand, long feeAmount, long liquidAmount) {
    }
}
