package ar.edu.debates.debate.feature.mediators.controller;

import ar.edu.debates.debate.config.SecurityConfiguration;
import ar.edu.debates.debate.feature.debates.service.DebateParticipationService;
import ar.edu.debates.debate.feature.mediators.service.MediatorAvailabilityService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(MediatorController.class)
@Import(SecurityConfiguration.class)
@ContextConfiguration(classes = {MediatorController.class, MediatorManagementSecurityTest.TestApplication.class})
class MediatorManagementSecurityTest {
    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApplication { }
    @Autowired MockMvc mvc;
    @MockitoBean MediatorAvailabilityService mediators;
    @MockitoBean DebateParticipationService participation;
    @MockitoBean JwtDecoder decoder;

    @Test
    void onlyAdminCanManageCuratedMediators() throws Exception {
        when(decoder.decode("admin-token")).thenReturn(jwt("admin-token", "admin"));
        when(decoder.decode("user-token")).thenReturn(jwt("user-token", "user"));
        when(mediators.getCuratedMediators()).thenReturn(List.of("mediator"));

        mvc.perform(put("/api/v1/mediators/curated/mediator")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/mediators/curated/mediator").header("Authorization", "Bearer user-token")
                .header("X-Account-Status", "ACTIVE")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/mediators/curated/mediator").header("Authorization", "Bearer user-token")
                .header("X-Account-Status", "ACTIVE")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/mediators/curated").header("Authorization", "Bearer user-token")
                .header("X-Account-Status", "ACTIVE")).andExpect(status().isForbidden());
        verifyNoInteractions(mediators);

        mvc.perform(put("/api/v1/mediators/curated/mediator").header("Authorization", "Bearer admin-token")
                .header("X-Account-Status", "ACTIVE")).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/mediators/curated").header("Authorization", "Bearer admin-token")
                .header("X-Account-Status", "ACTIVE")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value("mediator"));
        mvc.perform(delete("/api/v1/mediators/curated/mediator").header("Authorization", "Bearer admin-token")
                .header("X-Account-Status", "ACTIVE")).andExpect(status().isNoContent());
        verify(mediators).addMediator("mediator");
        verify(mediators).removeMediator("mediator");
    }

    private static Jwt jwt(String token, String role) {
        return Jwt.withTokenValue(token).header("alg", "RS256").subject(role + "-sub")
                .claim("realm_access", Map.of("roles", List.of(role)))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
    }
}
