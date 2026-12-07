package ar.edu.debates.gateway.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Covers the gateway's security contract end to end: unauthenticated access is rejected,
 * public reads are allowed without a token, {@code /internal/**} is never reachable through
 * the gateway, and an authenticated request is forwarded to the downstream service with the
 * account-status header attached (see compromiso-catedra.txt sección 14, comprobaciones 1 y 3).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SecurityConfigIntegrationTest {

    private static final String ISSUER = "http://127.0.0.1";
    private static final String DEBATE_PATH = "/api/v1/debates/00000000-0000-0000-0000-000000000001";
    private static HttpServer identity;
    private static HttpServer downstream;
    private static RSAKey key;
    private static final AtomicReference<com.sun.net.httpserver.Headers> lastDownstreamHeaders = new AtomicReference<>();
    private static final AtomicReference<String> lastDownstreamPath = new AtomicReference<>();
    private static final AtomicReference<String> fallbackAccountStatus = new AtomicReference<>("ACTIVE");

    @LocalServerPort
    private int port;

    @MockitoBean
    private ReactiveStringRedisTemplate redisTemplate;

    @BeforeEach
    void allowRateLimitedRequests() {
        doReturn(Flux.just(List.of(1L, 39L))).when(redisTemplate)
                .execute(any(RedisScript.class), anyList(), anyList());
    }

    @BeforeAll
    static void startFakeKeycloakAndDownstream() throws Exception {
        key = new RSAKeyGenerator(2048).keyID("test-key").generate();

        identity = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        identity.createContext("/jwks", exchange -> {
            byte[] bytes = ("{\"keys\":[" + key.toPublicJWK().toJSONString() + "]}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        identity.createContext("/token", exchange -> {
            byte[] bytes = "{\"access_token\":\"gateway-service-token\",\"token_type\":\"Bearer\",\"expires_in\":300}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        identity.start();

        downstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        downstream.createContext("/", exchange -> {
            lastDownstreamHeaders.set(exchange.getRequestHeaders());
            lastDownstreamPath.set(exchange.getRequestURI().getPath());
            byte[] bytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        downstream.createContext("/internal/users/", exchange -> {
            lastDownstreamHeaders.set(exchange.getRequestHeaders());
            lastDownstreamPath.set(exchange.getRequestURI().getPath());
            byte[] bytes = ("{\"status\":\"" + fallbackAccountStatus.get() + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        downstream.start();
    }

    @AfterAll
    static void stopFakeKeycloakAndDownstream() {
        if (identity != null) identity.stop(0);
        if (downstream != null) downstream.stop(0);
    }

    @DynamicPropertySource
    static void overrideDownstreamAndIdentity(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> baseUrl(identity) + "/jwks");
        registry.add("USER_SERVICE_URL", () -> baseUrl(downstream));
        registry.add("DEBATE_SERVICE_URL", () -> baseUrl(downstream));
        registry.add("VOTING_SERVICE_URL", () -> baseUrl(downstream));
        registry.add("APP_SECURITY_TOKEN_URI", () -> baseUrl(identity) + "/token");
    }

   @BeforeEach
    void clearRecordedRequest() {
        lastDownstreamHeaders.set(null);
        fallbackAccountStatus.set("ACTIVE");
    }
    private WebTestClient client() {
        return WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + port)
                .build();
    }

    private void stubAccountStatus(String status) {
        @SuppressWarnings("unchecked")
        ReactiveValueOperations<String, String> valueOps = mock(ReactiveValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenReturn(status == null ? Mono.empty() : Mono.just(status));
    }

    private void stubRedisFailure() {
        @SuppressWarnings("unchecked")
        ReactiveValueOperations<String, String> valueOps = mock(ReactiveValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenReturn(Mono.error(new RedisConnectionFailureException("down")));
    }

    @Test
    void rejectsAWriteRequestWithoutATokenWith401() {
        client().post().uri("/api/v1/debates").exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void allowsHealthChecksWithoutAToken() {
        // permitAll means no auth challenge; the aggregated health outcome itself depends on
        // live infrastructure (e.g. Redis) that isn't part of this security test.
        client().get().uri("/actuator/health").exchange()
                .expectStatus().value(status -> assertThat(status).isNotIn(401, 403));
    }

    @Test
    void exposesTheAggregatedSwaggerConfigurationWithoutAuthentication() {
        client().get().uri("/v3/api-docs/swagger-config").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.urls[0].url").isEqualTo("/docs/debate/v3/api-docs")
                .jsonPath("$.urls[1].url").isEqualTo("/docs/user/v3/api-docs")
                .jsonPath("$.urls[2].url").isEqualTo("/docs/voting/v3/api-docs");
    }

    @Test
    void rewritesServiceOpenApiPathsAndExposesThemWithoutAuthentication() {
        client().get().uri("/docs/user/v3/api-docs").exchange()
                .expectStatus().isOk();

        assertThat(lastDownstreamPath.get()).isEqualTo("/v3/api-docs");
    }

    @Test
    void allowsPublicReadsOfRankingsDebatesAndProfilesWithoutAToken() {
        client().get().uri("/api/v1/rankings").exchange().expectStatus().isOk();
        client().get().uri("/api/v1/rankings/42").exchange().expectStatus().isOk();
        client().get().uri(DEBATE_PATH).exchange().expectStatus().isOk();
        client().get().uri("/api/v1/debates/42").exchange().expectStatus().isOk();
        // compromiso-catedra.txt sección 10: la lectura de perfiles es pública.
        // user-service expone esta misma ruta con ProfileResponses.PublicProfile,
        // que no incluye email, accountStatus ni suspendedUntil.
        client().get().uri("/api/v1/users/alice").exchange().expectStatus().isOk();
    }

    @Test
    void doesNotMakeTheAdminUsersEndpointPublicEvenThoughItSharesThePrefix() {
        client().post().uri("/api/v1/admin/users/some-sub/status").exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void neverRoutesInternalEndpointsThroughTheGatewayEvenWithAValidToken() {
        client().get().uri("/internal/users/some-sub/eligibility")
                .header("Authorization", "Bearer " + token("some-sub", "service"))
                .exchange()
                .expectStatus().isForbidden();
        assertThat(lastDownstreamHeaders.get()).isNull();
    }

    @Test
    void forwardsAnAuthenticatedRequestWithTheAccountStatusHeaderAttached() {
        stubAccountStatus("ACTIVE");

        String authorization = "Bearer " + token("alice-sub", "user");
        client().post().uri("/api/v1/debates")
                .header("Authorization", authorization)
                .exchange()
                .expectStatus().isOk();

        assertThat(lastDownstreamHeaders.get().getFirst("X-Account-Status")).isEqualTo("ACTIVE");
        assertThat(lastDownstreamHeaders.get().getFirst("Authorization")).isEqualTo(authorization);
    }

    @Test
    void aClientCannotForgeTheAccountStatusHeaderItself() {
        stubAccountStatus("ACTIVE");

        client().post().uri("/api/v1/debates")
                .header("Authorization", "Bearer " + token("alice-sub", "user"))
                .header("X-Account-Status", "BANNED")
                .exchange()
                .expectStatus().isOk();

        // the gateway must have recomputed it from Redis, discarding whatever the caller sent
        assertThat(lastDownstreamHeaders.get().getFirst("X-Account-Status")).isEqualTo("ACTIVE");
        verify(redisTemplate, atLeastOnce()).opsForValue();
    }

    @Test
    void stripsAClientSuppliedStatusFromAnAnonymousPublicRead() {
        client().get().uri(DEBATE_PATH)
                .header("X-Account-Status", "ACTIVE")
                .exchange()
                .expectStatus().isOk();
        assertThat(lastDownstreamHeaders.get().getFirst("X-Account-Status")).isNull();
    }

    @Test
    void rejectsABannedAccountWithoutForwarding() {
        stubAccountStatus("BANNED");
        client().post().uri("/api/v1/debates")
                .header("Authorization", "Bearer " + token("alice-sub", "user"))
                .header("X-Account-Status", "ACTIVE")
                .exchange()
                .expectStatus().isForbidden();
        assertThat(lastDownstreamHeaders.get()).isNull();
    }

    @Test
    void queriesUserServiceOnCacheMissAndEnforcesReturnedStatus() {
        stubAccountStatus(null);
        fallbackAccountStatus.set("BANNED");

        client().post().uri("/api/v1/debates")
                .header("Authorization", "Bearer " + token("alice-sub", "user"))
                .exchange()
                .expectStatus().isForbidden();

        assertThat(lastDownstreamPath.get()).isEqualTo("/internal/users/alice-sub/status");
        assertThat(lastDownstreamHeaders.get().getFirst("Authorization")).isEqualTo("Bearer gateway-service-token");
    }

    @Test
    void forwardsAReadAsSuspendedIfRedisIsUnavailable() {
        stubRedisFailure();
        client().get().uri(DEBATE_PATH)
                .header("Authorization", "Bearer " + token("alice-sub", "user"))
                .exchange()
                .expectStatus().isOk();
        assertThat(lastDownstreamHeaders.get().getFirst("X-Account-Status")).isEqualTo("SUSPENDED");
    }

    @Test
    void rejectsAWritingRequestIfRedisIsUnavailable() {
        stubRedisFailure();
        client().post().uri("/api/v1/debates")
                .header("Authorization", "Bearer " + token("alice-sub", "user"))
                .exchange()
                .expectStatus().isEqualTo(503);
        assertThat(lastDownstreamHeaders.get()).isNull();
    }

    @Test
    void rejectsAForeignIssuedToken() {

        client().post().uri("/api/v1/debates")
                .header("Authorization", "Bearer " + tokenWithIssuer("alice-sub", "user", "http://not-our-realm"))
                .exchange()
                .expectStatus().isUnauthorized();
        assertThat(lastDownstreamHeaders.get()).isNull();
    }

    @Test
    void rejectsAnExpiredToken() {
        client().post().uri("/api/v1/debates")
                .header("Authorization", "Bearer " + signedToken("alice-sub", "user", ISSUER, Instant.now().minusSeconds(300)))
                .exchange()
                .expectStatus().isUnauthorized();
        assertThat(lastDownstreamHeaders.get()).isNull();
    }

    @Test
    void degradesRateLimiterAndAccountStatusGracefullyWhenRedisIsCompletelyDown() {
        doReturn(Flux.error(new RedisConnectionFailureException("redis down"))).when(redisTemplate)
                .execute(any(RedisScript.class), anyList(), anyList());
        stubRedisFailure();

        // Lectura autenticada: rate limiter hace fail-open y estado de cuenta degrada a SUSPENDED
        client().get().uri(DEBATE_PATH)
                .header("Authorization", "Bearer " + token("alice-sub", "user"))
                .exchange()
                .expectStatus().isOk();
        assertThat(lastDownstreamHeaders.get().getFirst("X-Account-Status")).isEqualTo("SUSPENDED");

        // Escritura autenticada: rate limiter hace fail-open y estado de cuenta corta con 503
        lastDownstreamHeaders.set(null);
        client().post().uri("/api/v1/debates")
                .header("Authorization", "Bearer " + token("alice-sub", "user"))
                .exchange()
                .expectStatus().isEqualTo(503);
        assertThat(lastDownstreamHeaders.get()).isNull();
    }

    @Test
    void rejectsRequestsWith429WhenRateLimitQuotaIsExhausted() {
        doReturn(Flux.just(List.of(0L, 0L))).when(redisTemplate)
                .execute(any(RedisScript.class), anyList(), anyList());

        client().get().uri(DEBATE_PATH)
                .exchange()
                .expectStatus().isEqualTo(429);
        assertThat(lastDownstreamHeaders.get()).isNull();
    }

    private static String token(String sub, String role) {
        return tokenWithIssuer(sub, role, ISSUER);
    }

    private static String tokenWithIssuer(String sub, String role, String issuer) {
        return signedToken(sub, role, issuer, Instant.now().plusSeconds(900));
    }

    private static String signedToken(String sub, String role, String issuer, Instant expiration) {
        try {
            Instant now = Instant.now();
            var claims = new JWTClaimsSet.Builder().issuer(issuer).subject(sub)
                    .issueTime(Date.from(now.minusSeconds(600))).expirationTime(Date.from(expiration))
                    .claim("preferred_username", sub)
                    .claim("realm_access", Map.of("roles", List.of(role)))
                    .build();
            var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String baseUrl(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }
}
