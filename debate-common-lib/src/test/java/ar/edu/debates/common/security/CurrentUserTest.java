package ar.edu.debates.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CurrentUserTest {

    @Test
    void extractsSubUsernameAndVerifiedEmailFromTheToken() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", "sub-123")
                .claim("preferred_username", "alice")
                .claim("email", "alice@test.local")
                .claim("email_verified", true)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();

        CurrentUser user = CurrentUser.from(new JwtAuthenticationToken(jwt, List.of()));

        assertThat(user.sub()).isEqualTo("sub-123");
        assertThat(user.username()).isEqualTo("alice");
        assertThat(user.email()).isEqualTo("alice@test.local");
        assertThat(user.emailVerified()).isTrue();
    }

    @Test
    void defaultsEmailVerifiedToFalseWhenTheClaimIsMissing() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("sub", "sub-456")
                .claim("preferred_username", "bob")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();

        CurrentUser user = CurrentUser.from(new JwtAuthenticationToken(jwt, List.of()));

        assertThat(user.emailVerified()).isFalse();
        assertThat(user.email()).isNull();
    }
}
