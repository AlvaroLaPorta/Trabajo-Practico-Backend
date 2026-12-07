package ar.edu.debates.user.config;

import ar.edu.debates.common.api.AccountStatus;
import ar.edu.debates.user.feature.profile.controller.UserController;
import ar.edu.debates.user.feature.profile.service.UserProfileService;
import ar.edu.debates.user.feature.scoring.service.UserScoringService;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UserController.class)
@Import(SecurityConfiguration.class)
@ContextConfiguration(classes = {UserController.class, ServiceRoleSecurityTest.TestApplication.class})
class ServiceRoleSecurityTest {
    @SpringBootConfiguration @EnableAutoConfiguration
    static class TestApplication { }

    @Autowired MockMvc mvc;
    @MockitoBean UserProfileService profiles;
    @MockitoBean UserScoringService scoring;
    @MockitoBean JwtDecoder decoder;

    @Test
    void onlyAuthorizedServiceClientsCanAccessInternalEndpoints() throws Exception {
        when(decoder.decode("user-token")).thenReturn(jwt("user-token", "user", "debate-platform-postman"));
        when(decoder.decode("admin-token")).thenReturn(jwt("admin-token", "admin", "debate-platform-postman"));
        when(decoder.decode("debate-service-token")).thenReturn(jwt("debate-service-token", "service", "debate-service"));
        when(decoder.decode("gateway-service-token")).thenReturn(jwt("gateway-service-token", "service", "api-gateway"));
        when(decoder.decode("voting-service-token")).thenReturn(jwt("voting-service-token", "service", "voting-service"));
        when(profiles.getAccountStatusAndRefreshCache("some-user")).thenReturn(AccountStatus.ACTIVE);

        var eligibilityUrl = "/internal/users/some-user/eligibility?categoryId=1";
        var statusUrl = "/internal/users/some-user/status";

        mvc.perform(get(eligibilityUrl)).andExpect(status().isUnauthorized());
        mvc.perform(get(eligibilityUrl).header("Authorization", "Bearer user-token").header("X-Account-Status", "ACTIVE"))
                .andExpect(status().isForbidden());
        mvc.perform(get(eligibilityUrl).header("Authorization", "Bearer admin-token").header("X-Account-Status", "ACTIVE"))
                .andExpect(status().isForbidden());
        mvc.perform(get(eligibilityUrl).header("Authorization", "Bearer gateway-service-token"))
                .andExpect(status().isForbidden());
        mvc.perform(get(eligibilityUrl).header("Authorization", "Bearer voting-service-token"))
                .andExpect(status().isForbidden());
        mvc.perform(get(statusUrl).header("Authorization", "Bearer debate-service-token"))
                .andExpect(status().isForbidden());
        mvc.perform(get(statusUrl).header("Authorization", "Bearer voting-service-token"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(profiles);

        mvc.perform(get(eligibilityUrl).header("Authorization", "Bearer debate-service-token"))
                .andExpect(status().isOk());
        verify(profiles).getEligibility("some-user", 1L);

        mvc.perform(get(statusUrl).header("Authorization", "Bearer gateway-service-token"))
                .andExpect(status().isOk());
        verify(profiles).getAccountStatusAndRefreshCache("some-user");
        var provisionUrl = "/internal/users/eligibility";
        var body = "{\"sub\":\"new-sub\",\"username\":\"new-user\","
                + "\"email\":\"new@example.test\",\"emailVerified\":true,\"categoryId\":1}";
        mvc.perform(post(provisionUrl).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("Authorization", "Bearer user-token").header("X-Account-Status", "ACTIVE"))
                .andExpect(status().isForbidden());
        mvc.perform(post(provisionUrl).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("Authorization", "Bearer debate-service-token"))
                .andExpect(status().isOk());
        verify(profiles).getOrProvisionEligibility(any(), eq(1L));
    }

    @Test
    void serviceOnlyTokenCannotUseAuthenticatedUserEndpoints() throws Exception {
        when(decoder.decode("service-token")).thenReturn(jwt("service-token", "service", "debate-service"));
        when(decoder.decode("user-token")).thenReturn(jwt("user-token", "user", "debate-platform-postman"));

        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer service-token"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/users/me").header("Authorization", "Bearer service-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"Nombre\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(profiles);

        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer user-token")
                        .header("X-Account-Status", "ACTIVE"))
                .andExpect(status().isOk());
        verify(profiles).getOrProvisionCurrentUser(any());
        mvc.perform(put("/api/v1/users/me").header("Authorization", "Bearer user-token")
                        .header("X-Account-Status", "ACTIVE").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Nombre\"}"))
                .andExpect(status().isOk());
        verify(profiles).updateCurrentUser(any(), any());
    }

    private static Jwt jwt(String token, String role, String azp) {
        return Jwt.withTokenValue(token).header("alg", "RS256").subject(role + "-sub")
                .claim("azp", azp)
                .claim("preferred_username", role).claim("email", role + "@example.test")
                .claim("realm_access", Map.of("roles", List.of(role)))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
    }
}