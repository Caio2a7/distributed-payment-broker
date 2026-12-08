package br.ufrn.dpb.orchestrator.controller;

import br.ufrn.dpb.orchestrator.client.AiClient;
import br.ufrn.dpb.orchestrator.client.LegacyClient;
import br.ufrn.dpb.orchestrator.config.SecurityConfig;
import br.ufrn.dpb.orchestrator.dto.PaymentRequest;
import br.ufrn.dpb.orchestrator.dto.PaymentResponse;
import br.ufrn.dpb.orchestrator.service.AuthService;
import br.ufrn.dpb.orchestrator.service.PaymentService;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// sem o application.yml: ele importa Config Server e Vault, que nao existem no teste
@WebMvcTest(properties = {
    "spring.config.location=optional:classpath:/sem-config/",
    "spring.cloud.config.enabled=false",
    "spring.cloud.vault.enabled=false",
    "dpb.jwt-secret=segredo-de-teste-com-pelo-menos-32-bytes",
    "dpb.admin-email=admin@dpb.local"
})
@Import(SecurityConfig.class)
class SecurityRulesTest {
    private static final String MID = "100202600000001";
    private static final String PAYMENT = """
        {"mid":"100202699999999","operation":"PAYMENT","cardNumber":"4111111111111111","expMonth":12,"expYear":2030,"amount":3300,"installments":1}
        """;

    @Autowired
    MockMvc mvc;
    @Autowired
    JwtEncoder encoder;
    @MockitoBean
    PaymentService payments;
    @MockitoBean
    AuthService auth;
    @MockitoBean
    AiClient ai;
    @MockitoBean
    LegacyClient legacy;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String role) {
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder().subject("conta-1").expiresAt(Instant.now().plusSeconds(60))
            .claim(SecurityConfig.ROLE_CLAIM, role);
        if (role.equals("MERCHANT")) {
            claims.claim(SecurityConfig.MID_CLAIM, MID);
        }
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build())).getTokenValue();
        return request.header("Authorization", "Bearer " + token);
    }

    @Test
    void semTokenNaoPagaMasCadastroELoginSaoAbertos() throws Exception {
        mvc.perform(post("/payments").contentType(MediaType.APPLICATION_JSON).content(PAYMENT)).andExpect(status().isUnauthorized());
        mvc.perform(post("/payments").header("Authorization", "Bearer forjado.invalido.x")
            .contentType(MediaType.APPLICATION_JSON).content(PAYMENT)).andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
    }

    @Test
    void cadaPapelSoAlcancaOQueLheCabe() throws Exception {
        when(auth.merchants("PENDING")).thenReturn(List.of());
        mvc.perform(as(post("/admin/merchants/x/approve"), "MERCHANT")).andExpect(status().isForbidden());
        mvc.perform(as(get("/admin/merchants"), "MERCHANT")).andExpect(status().isForbidden());
        mvc.perform(as(get("/admin/merchants"), "SUPPORT")).andExpect(status().isOk());
        mvc.perform(as(post("/admin/merchants/x/approve"), "SUPPORT")).andExpect(status().isForbidden());
        mvc.perform(as(post("/admin/merchants/x/approve"), "ADMIN")).andExpect(status().isOk());
        mvc.perform(as(post("/payments").contentType(MediaType.APPLICATION_JSON).content(PAYMENT), "ADMIN"))
            .andExpect(status().isForbidden());
    }

    @Test
    void pagamentoUsaOMidDoTokenEExigeChave() throws Exception {
        when(payments.process(any(), eq("pedido-0001"))).thenReturn(new PaymentResponse("COMPLETED", "fp", 3234L, null, null));
        mvc.perform(as(post("/payments").contentType(MediaType.APPLICATION_JSON).content(PAYMENT), "MERCHANT"))
            .andExpect(status().isBadRequest());
        mvc.perform(as(post("/payments").header("Idempotency-Key", "pedido-0001")
            .contentType(MediaType.APPLICATION_JSON).content(PAYMENT), "MERCHANT")).andExpect(status().isOk());

        ArgumentCaptor<PaymentRequest> sent = ArgumentCaptor.forClass(PaymentRequest.class);
        verify(payments).process(sent.capture(), eq("pedido-0001"));
        assertEquals(MID, sent.getValue().mid());
    }
}
