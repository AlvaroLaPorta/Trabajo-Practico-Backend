package ar.edu.debates.common.security;

import ar.edu.debates.common.api.AccountStatus;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;

public class AccountStatusHeaderFilter extends OncePerRequestFilter {
    public static final String HEADER_NAME = "X-Account-Status";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || hasServiceRole(authentication)) {
            filterChain.doFilter(request, response);
            return;
        }

        String header = request.getHeader(HEADER_NAME);
        if (header == null || header.isBlank()) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN,
                    "El Gateway no propagó el estado de la cuenta");
            return;
        }
        String status = header.trim().toUpperCase(Locale.ROOT);
        if (AccountStatus.BANNED.name().equals(status)) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "La cuenta está baneada");
            return;
        }
        if (!AccountStatus.ACTIVE.name().equals(status) && !AccountStatus.SUSPENDED.name().equals(status)) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST,
                    "El Gateway propagó un estado de cuenta inválido");
            return;
        }
        if (AccountStatus.SUSPENDED.name().equals(status) && !isPassiveRequest(request)) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN,
                    "La cuenta suspendida solo puede usar funciones pasivas");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static boolean hasServiceRole(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_SERVICE"::equals);
    }

    private static boolean isPassiveRequest(HttpServletRequest request) {
        String path = request.getRequestURI();
        String method = request.getMethod();
        if ("GET".equals(method)) {
            return !path.startsWith("/internal/");
        }
        return ("POST".equals(method) && "/api/v1/votes".equals(path))
                || ("POST".equals(method)
                && path.matches("/api/v1/votes/debates/[^/]+/mediator-rating"))
                || ("PUT".equals(method)
                && path.matches("/api/v1/votes/debates/[^/]+/subscription"));
    }
}
