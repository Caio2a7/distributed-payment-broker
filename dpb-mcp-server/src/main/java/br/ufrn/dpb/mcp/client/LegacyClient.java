package br.ufrn.dpb.mcp.client;

import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;

import java.util.List;

public interface LegacyClient {
    @GetExchange("/ledger/balance")
    long balance(@RequestHeader("X-Merchant-Id") String mid);

    @GetExchange("/ledger/statement")
    List<StatementEntry> statement(@RequestHeader("X-Merchant-Id") String mid, @RequestParam int limit);

    @GetExchange("/fees/quote")
    FeeQuote quote(@RequestParam String cardNumber, @RequestParam long amount, @RequestParam long installments);

    record StatementEntry(String at, String type, long amount, long balance) {
    }

    record FeeQuote(String brand, long feeAmount, long liquidAmount) {
    }
}
