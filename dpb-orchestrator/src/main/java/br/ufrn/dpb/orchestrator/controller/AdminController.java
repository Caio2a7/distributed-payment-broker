package br.ufrn.dpb.orchestrator.controller;

import br.ufrn.dpb.orchestrator.client.LegacyClient.AccountView;
import br.ufrn.dpb.orchestrator.service.AuthService;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// SUPPORT so consulta, ADMIN decide os cadastros e cria a equipe (regras no SecurityConfig)
@RestController
public class AdminController {
    private final AuthService auth;

    public AdminController(AuthService auth) {
        this.auth = auth;
    }

    public record RejectRequest(String reason) {
    }

    public record StaffRequest(String email, String password, String role) {
    }

    @GetMapping("/admin/merchants")
    public List<AccountView> merchants(@RequestParam(defaultValue = "PENDING") String status) {
        return auth.merchants(status);
    }

    @PostMapping("/admin/merchants/{id}/approve")
    public AccountView approve(@PathVariable String id) {
        return auth.approve(id);
    }

    @PostMapping("/admin/merchants/{id}/reject")
    public AccountView reject(@PathVariable String id, @RequestBody RejectRequest r) {
        return auth.reject(id, r.reason());
    }

    @PostMapping("/admin/staff")
    @ResponseStatus(HttpStatus.CREATED)
    public AccountView staff(@RequestBody StaffRequest r) {
        return auth.createStaff(r.email(), r.password(), r.role());
    }
}
