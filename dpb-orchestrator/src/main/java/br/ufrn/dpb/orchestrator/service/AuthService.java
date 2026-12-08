package br.ufrn.dpb.orchestrator.service;

import br.ufrn.dpb.orchestrator.client.LegacyClient;
import br.ufrn.dpb.orchestrator.client.LegacyClient.AccountView;
import br.ufrn.dpb.orchestrator.client.LegacyClient.Credentials;
import br.ufrn.dpb.orchestrator.config.SecurityConfig;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

@Service
public class AuthService {
    private static final Logger LOGGER = Logger.getLogger(AuthService.class.getName());
    private static final Duration TOKEN_TTL = Duration.ofHours(1);
    private static final Set<String> STATUSES = Set.of("PENDING", "ACTIVE", "REJECTED");
    private static final Set<String> STAFF_ROLES = Set.of("SUPPORT", "ADMIN");

    private final LegacyClient legacy;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwt;
    private final String adminEmail;
    private final String adminPassword;
    // hash de uma senha qualquer: e-mail inexistente gasta o mesmo tempo de BCrypt que senha errada
    private final String dummyHash;

    public AuthService(LegacyClient legacy, PasswordEncoder passwords, JwtEncoder jwt,
                       @Value("${dpb.admin-email}") String adminEmail, @Value("${dpb.admin-password:}") String adminPassword) {
        this.legacy = legacy;
        this.passwords = passwords;
        this.jwt = jwt;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.dummyHash = passwords.encode("senha-que-ninguem-usa");
    }

    public record Token(String accessToken, String tokenType, long expiresIn, String role, String mid) {
    }

    public AccountView register(String email, String password, String tradingName, String cnpj) {
        checkPassword(password);
        if (email == null || tradingName == null || cnpj == null) {
            throw new IllegalArgumentException("email, password, tradingName e cnpj sao obrigatorios");
        }
        return legacy.register(email, passwords.encode(password), tradingName, cnpj.replaceAll("[./-]", ""));
    }

    public Token login(String email, String password) {
        Credentials account = null;
        if (email != null && password != null) {
            try {
                account = legacy.credentials(email);
            } catch (WebClientResponseException.NotFound e) {
                passwords.matches(password, dummyHash);
            }
        }
        if (account == null || !passwords.matches(password, account.passwordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "e-mail ou senha invalidos");
        }
        if (!"ACTIVE".equals(account.status())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "cadastro " + account.status() + ": aguarde a aprovacao do ADMIN");
        }
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
            .issuer("dpb-orchestrator")
            .subject(account.id())
            .issuedAt(now)
            .expiresAt(now.plus(TOKEN_TTL))
            .claim("email", account.email())
            .claim(SecurityConfig.ROLE_CLAIM, account.role());
        if (account.mid() != null) {
            claims.claim(SecurityConfig.MID_CLAIM, account.mid());
        }
        String token = jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build())).getTokenValue();
        return new Token(token, "Bearer", TOKEN_TTL.toSeconds(), account.role(), account.mid());
    }

    public List<AccountView> merchants(String status) {
        if (!STATUSES.contains(status)) {
            throw new IllegalArgumentException("status deve ser um de " + STATUSES);
        }
        return legacy.list(status);
    }

    public AccountView approve(String id) {
        return legacy.approve(id);
    }

    public AccountView reject(String id, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason e obrigatorio");
        }
        return legacy.reject(id, reason);
    }

    public AccountView createStaff(String email, String password, String role) {
        checkPassword(password);
        if (email == null || !STAFF_ROLES.contains(role)) {
            throw new IllegalArgumentException("email obrigatorio e role SUPPORT ou ADMIN");
        }
        return legacy.createStaff(email, passwords.encode(password), role);
    }

    private static void checkPassword(String password) {
        // BCrypt so usa os primeiros 72 bytes
        if (password == null || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("senha deve ter de 12 a 72 bytes");
        }
    }

    // primeiro ADMIN vem do Vault: tenta ate o ledger responder, e-mail ja cadastrado conta como feito
    @EventListener(ApplicationReadyEvent.class)
    public void bootstrapAdmin() {
        if (adminPassword.isBlank()) {
            LOGGER.warning("dpb.admin-password vazio: nenhum ADMIN criado");
            return;
        }
        Thread.ofVirtual().name("dpb-admin-bootstrap").start(() -> {
            while (true) {
                try {
                    legacy.createStaff(adminEmail, passwords.encode(adminPassword), "ADMIN");
                    LOGGER.info(() -> "ADMIN " + adminEmail + " criado no ledger");
                    return;
                } catch (WebClientResponseException.UnprocessableContent e) {
                    // 422 do ledger: o e-mail ja tem conta, entao o ADMIN ja existe
                    LOGGER.info(() -> "ADMIN nao recriado: " + e.getResponseBodyAsString());
                    return;
                } catch (RuntimeException e) {
                    LOGGER.warning(() -> "ledger indisponivel para criar o ADMIN, nova tentativa em 5 s: " + e.getMessage());
                }
                try {
                    Thread.sleep(5_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        });
    }
}
