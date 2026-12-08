package br.ufrn.dpb.orchestrator.controller;

import br.ufrn.dpb.orchestrator.client.LegacyClient.AccountView;
import br.ufrn.dpb.orchestrator.service.AuthService;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    public record RegisterRequest(String email, String password, String tradingName, String cnpj) {
    }

    public record LoginRequest(String email, String password) {
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AccountView register(@RequestBody RegisterRequest r) {
        return auth.register(r.email(), r.password(), r.tradingName(), r.cnpj());
    }

    @PostMapping("/auth/login")
    public AuthService.Token login(@RequestBody LoginRequest r) {
        return auth.login(r.email(), r.password());
    }
}
