package br.ufrn.dpb.mcp.tool;

import br.ufrn.dpb.mcp.client.LegacyClient;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class DpbTools {
    // cartoes de teste publicos: a taxa depende so da bandeira e nenhum numero real passa pelo LLM
    private static final Map<String, String> TEST_CARD = Map.of(
        "VISA", "4111111111111111",
        "MASTERCARD", "5555555555554444",
        "ELO", "4011780000000006",
        "AMEX", "378282246310005",
        "HIPERCARD", "6062820000000003");

    private final LegacyClient legacy;

    public DpbTools(LegacyClient legacy) {
        this.legacy = legacy;
    }

    // reais ja formatados: o LLM erra a conversao de centavos
    public record Saldo(long centavos, String reais) {
    }

    public record Lancamento(String data, String tipo, long centavos, String reais, String saldoReais) {
    }

    @Tool(name = "saldo", description = "Saldo atual do lojista, em centavos e ja formatado em reais.")
    public Saldo saldo(@ToolParam(description = "mid do lojista, 15 digitos") String mid) {
        long cents = legacy.balance(checkMid(mid));
        return new Saldo(cents, reais(cents));
    }

    @Tool(name = "extrato", description = "Ultimos lancamentos do lojista (CREDIT ou REFUND), do mais recente ao mais antigo. Valores em centavos.")
    public List<Lancamento> extrato(
        @ToolParam(description = "mid do lojista, 15 digitos") String mid,
        @ToolParam(description = "quantidade de lancamentos, de 1 a 20") int limite) {
        if (limite < 1 || limite > 20) {
            throw new IllegalArgumentException("limite deve estar entre 1 e 20");
        }
        return legacy.statement(checkMid(mid), limite).stream()
            .map(e -> new Lancamento(e.at(), e.type(), e.amount(), reais(e.amount()), reais(e.balance())))
            .toList();
    }

    @Tool(name = "cotar_taxa", description = "Cota a taxa (MDR) de uma venda: devolve a taxa e o valor liquido, em centavos.")
    public LegacyClient.FeeQuote cotarTaxa(
        @ToolParam(description = "bandeira: VISA, MASTERCARD, ELO, AMEX ou HIPERCARD") String bandeira,
        @ToolParam(description = "valor da venda em centavos") long valor,
        @ToolParam(description = "numero de parcelas, de 1 a 12") int parcelas) {
        String card = TEST_CARD.get(bandeira == null ? "" : bandeira.toUpperCase());
        if (card == null) {
            throw new IllegalArgumentException("bandeira deve ser uma de " + TEST_CARD.keySet());
        }
        if (valor <= 0 || parcelas < 1 || parcelas > 12) {
            throw new IllegalArgumentException("valor deve ser positivo e parcelas entre 1 e 12");
        }
        return legacy.quote(card, valor, parcelas);
    }

    private static String reais(long cents) {
        return NumberFormat.getCurrencyInstance(Locale.of("pt", "BR")).format(cents / 100.0);
    }

    private static String checkMid(String mid) {
        if (mid == null || !mid.matches("\\d{15}")) {
            throw new IllegalArgumentException("mid deve ter 15 digitos");
        }
        return mid;
    }
}
