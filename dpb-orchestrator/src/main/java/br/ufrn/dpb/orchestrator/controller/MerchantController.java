package br.ufrn.dpb.orchestrator.controller;

import br.ufrn.dpb.orchestrator.client.LegacyClient;
import br.ufrn.dpb.orchestrator.client.LegacyClient.StatementEntry;
import br.ufrn.dpb.orchestrator.config.SecurityConfig;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class MerchantController {
    private final LegacyClient legacy;

    public MerchantController(LegacyClient legacy) {
        this.legacy = legacy;
    }

    public record Me(String mid, String email, long balance, List<StatementEntry> statement) {
    }

    @GetMapping("/merchants/me")
    public Me me(@AuthenticationPrincipal Jwt jwt) {
        String mid = jwt.getClaimAsString(SecurityConfig.MID_CLAIM);
        return new Me(mid, jwt.getClaimAsString("email"), legacy.balance(mid), legacy.statement(mid, 10));
    }
}
