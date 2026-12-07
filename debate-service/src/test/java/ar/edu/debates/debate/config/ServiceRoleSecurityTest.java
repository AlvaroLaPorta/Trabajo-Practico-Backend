package ar.edu.debates.debate.config;

import ar.edu.debates.debate.feature.account.controller.AccountStatusController;
import ar.edu.debates.debate.feature.account.service.DebateAccountStatusService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AccountStatusController.class)
@Import(SecurityConfiguration.class)
@ContextConfiguration(classes = {AccountStatusController.class, ServiceRoleSecurityTest.TestApplication.class})
class ServiceRoleSecurityTest {
    @SpringBootConfiguration @EnableAutoConfiguration
    static class TestApplication { }

    @Autowired MockMvc mvc;
    @MockitoBean DebateAccountStatusService service;
    @MockitoBean JwtDecoder decoder;

    @Test
    void onlyUserServiceCanNotifyAccountStatus() throws Exception {
        when(decoder.decode("user-token")).thenReturn(jwt("user-token", "user", "debate-platform-postman"));
        when(decoder.decode("admin-token")).thenReturn(jwt("admin-token", "admin", "debate-platform-postman"));
        when(decoder.decode("user-service-token")).thenReturn(jwt("user-service-token", "service", "user-service"));
        when(decoder.decode("voting-service-token")).thenReturn(jwt("voting-service-token", "service", "voting-service"));
        when(decoder.decode("gateway-service-token")).thenReturn(jwt("gateway-service-token", "service", "api-gateway"));

        String url = "/internal/accounts/some-user/status-changed";
        String body = "{\"status\":\"SUSPENDED\",\"occurredAt\":\"2026-11-24T12:00:00Z\"}";

        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        for (String token : List.of("user-token", "admin-token", "voting-service-token", "gateway-service-token")) {
            mvc.perform(post(url).header("Authorization", "Bearer " + token)
                            .header("X-Account-Status", "ACTIVE").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);

        mvc.perform(post(url).header("Authorization", "Bearer user-service-token")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        verify(service).accountStatusChanged("some-user", "SUSPENDED", Instant.parse("2026-11-24T12:00:00Z"));
    }

    private static Jwt jwt(String token, String role, String azp) {
        return Jwt.withTokenValue(token).header("alg", "RS256").subject(role + "-sub")
                .claim("azp", azp)
                .claim("realm_access", Map.of("roles", List.of(role)))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
    }
}