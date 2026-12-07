package ar.edu.debates.common.security;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

public record CurrentUser(String sub, String username, String email, boolean emailVerified) {
    public static CurrentUser from(JwtAuthenticationToken authentication) {
        var token = authentication.getToken();
        return new CurrentUser(
                token.getSubject(),
                token.getClaimAsString("preferred_username"),
                token.getClaimAsString("email"),
                Boolean.TRUE.equals(token.getClaimAsBoolean("email_verified")));
    }
}
