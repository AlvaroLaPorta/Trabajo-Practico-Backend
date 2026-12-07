package ar.edu.debates.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.*;

import javax.sql.DataSource;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PlatformPostgresIT {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private static final Path ROOT = Path.of("..").toAbsolutePath().normalize();
    private static final String ISSUER = "http://integration-test-issuer";
    private static final Map<String, Process> PROCESSES = new LinkedHashMap<>();
    private static EmbeddedPostgres postgres;
    private static DataSource dataSource;
    private static HttpServer identity;
    private static final java.util.concurrent.atomic.AtomicBoolean googleAvailable = new java.util.concurrent.atomic.AtomicBoolean(true);
    private static RSAKey key;
    private static String userUrl, debateUrl, votingUrl;
    private static String redisContainerId;
    private static int redisPort;

    @BeforeAll
    static void startPlatform() throws Exception {
        postgres = EmbeddedPostgres.start();
        dataSource = postgres.getPostgresDatabase();
        execute(Files.readString(ROOT.resolve("database/migrations/V1__initial.sql")));
        for (String migration : List.of(
                "V5__virtual_debates.sql",
                "V6__account_status_outbox.sql",
                "V7__pending_score_penalties.sql",
                "V8__score_history.sql",
                "V9__offenses.sql",
                "V10__withdrawal_voting.sql")) {
            execute(Files.readString(ROOT.resolve("database/migrations/" + migration)));
        }
        execute(Files.readString(ROOT.resolve("database/migrations/V11__curated_mediators.sql")));
        execute(Files.readString(ROOT.resolve("database/migrations/V12__reputation_reconciliation.sql")));
        execute(Files.readString(ROOT.resolve("user-service/src/main/resources/db/manual/quartz_postgres.sql")));
        execute(Files.readString(ROOT.resolve("debate-service/src/main/resources/db/manual/quartz_postgres.sql")));
        execute(Files.readString(ROOT.resolve("voting-service/src/main/resources/db/manual/quartz_postgres.sql")));
        startIdentity();
        redisPort = availablePort();
        redisContainerId = startRedis(redisPort);
        userUrl = "http://127.0.0.1:" + availablePort();
        votingUrl = "http://127.0.0.1:" + availablePort();
        debateUrl = "http://127.0.0.1:" + availablePort();
        launch("user-service", userUrl);
        launch("voting-service", votingUrl);
        launch("debate-service", debateUrl);
        ready("user-service", userUrl + "/api/v1/rankings");
        ready("voting-service", votingUrl + "/api/v1/votes/health");
        ready("debate-service", debateUrl + "/api/v1/categories");
    }

    @AfterAll
    static void stopPlatform() throws Exception {
        for (Process process : PROCESSES.values()) process.destroy();
        for (Process process : PROCESSES.values()) {
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly();
        }
        if (identity != null) identity.stop(0);
        if (postgres != null) postgres.close();
        if (redisContainerId != null) {
            Process remove = new ProcessBuilder("docker", "rm", "-f", redisContainerId)
                    .redirectErrorStream(true).start();
            remove.waitFor(10, TimeUnit.SECONDS);
        }
    }

    private static String startRedis(int port) throws Exception {
        Process process = new ProcessBuilder(
                "docker", "run", "--rm", "-d", "-p", "127.0.0.1:" + port + ":6379", "redis:7-alpine")
                .redirectErrorStream(true).start();
        String id;
        try (var reader = process.inputReader()) { id = reader.readLine(); }
        if (!process.waitFor(30, TimeUnit.SECONDS) || process.exitValue() != 0 || id == null || id.isBlank()) {
            fail("No se pudo iniciar Redis para la prueba integral (se requiere Docker en PATH)");
        }
        return id.trim();
    }

    @Test @Order(0)
    void migrationPreservesExistingLocalPlaces() throws Exception {
        execute("alter table db_debate.place alter column name set not null, "
                + "alter column address set not null, alter column latitude set not null, "
                + "alter column longitude set not null");
        UUID id = UUID.randomUUID();
        update("insert into db_debate.place(id,google_place_id,name,address,latitude,longitude,active) values (?,?,?,?,0,0,true)",
                id, "legacy-place", "Lugar local", "Dirección local");
        execute(Files.readString(ROOT.resolve("database/migrations/V2__google_places.sql")));
        assertEquals("Lugar local", textScalar("select name from db_debate.place where id=?", id));
        update("delete from db_debate.place where id=?", id);
    }

    @Test @Order(1)
    void rankingsArePagedFilteredStableAndBounded() throws Exception {
        String indexes = Files.readString(ROOT.resolve("user-service/src/main/resources/db/manual/add_ranking_indexes.sql"));
        execute(indexes);
        execute(indexes);
        assertEquals(2, scalar("select count(*) from pg_indexes where schemaname='db_user' and indexname in ('idx_score_ranking','idx_score_category_ranking')"));
        for (String user : List.of("rank-a", "rank-b", "rank-c", "rank-other")) provision(user);
        score("rank-a", 91, 1300, 0);
        score("rank-b", 91, 1200, 0);
        score("rank-c", 91, 1200, 0);
        score("rank-other", 92, 1500, 0);

        JsonNode first = json(request("GET", userUrl + "/api/v1/rankings?categoryId=91&page=0&size=2", null, null, 200));
        assertEquals(3, first.path("totalElements").asInt());
        assertEquals(2, first.path("totalPages").asInt());
        assertEquals(0, first.path("number").asInt());
        assertEquals(2, first.path("size").asInt());
        assertEquals("rank-a", first.path("content").get(0).path("username").asText());
        assertEquals("rank-b", first.path("content").get(1).path("username").asText());
        JsonNode second = json(request("GET", userUrl + "/api/v1/rankings?categoryId=91&page=1&size=2", null, null, 200));
        assertEquals("rank-c", second.path("content").get(0).path("username").asText());
        assertEquals(1, second.path("content").size());
        JsonNode global = json(request("GET", userUrl + "/api/v1/rankings?size=1", null, null, 200));
        assertEquals("rank-other", global.path("content").get(0).path("username").asText());
        assertTrue(json(request("GET", userUrl + "/api/v1/rankings?categoryId=93", null, null, 200))
                .path("content").isEmpty());
        JsonNode beyondEnd = json(request("GET", userUrl + "/api/v1/rankings?categoryId=91&page=3&size=2", null, null, 200));
        assertTrue(beyondEnd.path("content").isEmpty());
        assertEquals(3, beyondEnd.path("totalElements").asInt());
        request("GET", userUrl + "/api/v1/rankings?size=101", null, null, 400);
        request("GET", userUrl + "/api/v1/rankings?page=-1", null, null, 400);
        request("GET", userUrl + "/api/v1/rankings?size=0", null, null, 400);
        request("GET", userUrl + "/api/v1/rankings?categoryId=0", null, null, 400);
    }

    @Test @Order(2)
    void resultFailureRollsBackAllUserChanges() throws Exception {
        provision("rollback-user");
        UUID id = UUID.randomUUID();
        String payload = """
                {"categoryId":88,"casual":true,"draw":false,"participants":[
                  {"userSub":"rollback-user","placement":1},{"userSub":"missing-user","placement":2}]}
                """;
        request("POST", userUrl + "/internal/results/" + id, token("service", true), payload, 400);
        assertEquals(0, scalar("select count(*) from db_user.applied_result where debate_id = ?", id));
        assertEquals(0, scalar("select count(*) from db_user.user_category_score s join db_user.user_profile u on u.id=s.user_id where u.keycloak_sub = ? and s.category_id=88", "rollback-user"));
    }

    @Test @Order(3)
    void debateVotingAndUserProcessOneResultAndRejectConcurrentDuplicateVotes() throws Exception {
        for (String user : List.of("debater-a", "debater-b", "mediator", "voter", "late-rater")) provision(user);
        long categoryId = insertCategory();
        UUID placeId = insertPlace();
        score("mediator", categoryId, 1000, 20);
        request("PUT", debateUrl + "/api/v1/mediators/curated/mediator", token("mediator", false), null, 403);
        request("PUT", debateUrl + "/api/v1/mediators/curated/mediator", tokenWithRole("admin", "admin"), null, 204);
        assertEquals("mediator", json(request("GET", debateUrl + "/api/v1/mediators/curated",
                tokenWithRole("admin", "admin"), null, 200)).get(0).asText());
        Instant start = Instant.now().plusSeconds(3700);
        request("PUT", debateUrl + "/api/v1/mediators/me/availability", token("mediator", false),
                JSON.writeValueAsString(Map.of("intervals", List.of(Map.of(
                        "availableFrom", start.minusSeconds(60).toString(),
                        "availableUntil", start.plusSeconds(3660).toString())))), 200);
        String create = JSON.writeValueAsString(Map.of("title", "Integration debate", "description", "Test",
                "categoryId", categoryId, "placeId", placeId.toString(), "ranked", false,
                "scheduledStart", start.toString(), "scheduledEnd", start.plusSeconds(3600).toString(),
                "format", "PRESENCIAL"));
        JsonNode debate = json(request("POST", debateUrl + "/api/v1/debates", token("debater-a", false), create, 201));
        UUID debateId = UUID.fromString(debate.path("id").asText());
        String debatePath = debateUrl + "/api/v1/debates/" + debateId;
        nudgeUntil("debate-lifecycle-trigger", () -> scalarUnchecked(
                "select count(*) from db_debate.debate where id=? and mediator_sub='mediator'", debateId) == 1);
        request("POST", debatePath + "/join", token("debater-b", false), null, 201);
        nudgeUntil("debate-lifecycle-trigger", () -> "ACEPTANDO".equals(debateState(debateId)));
        request("PUT", debatePath + "/stance", token("debater-a", false), "{\"posture\":\"A favor\"}", 200);
        request("PUT", debatePath + "/stance", token("debater-b", false), "{\"posture\":\"En contra\"}", 200);
        update("update db_debate.debate set scheduled_start = now() + interval '10 minutes' where id = ?", debateId);
        nudgeUntil("debate-lifecycle-trigger", () -> "PROGRAMADO".equals(debateState(debateId)));
        assertEquals(1, scalar("select count(*) from db_voting.debate_snapshot where debate_id = ?", debateId));

        request("PUT", votingUrl + "/api/v1/votes/debates/" + debateId + "/subscription",
                token("voter", false), "{\"role\":\"VOTER\"}", 200);
        request("PUT", votingUrl + "/api/v1/votes/debates/" + debateId + "/subscription",
                token("late-rater", false), "{\"role\":\"LISTENER\"}", 200);
        for (String user : List.of("debater-a", "debater-b", "mediator")) {
            request("POST", debatePath + "/check-in", token(user, false), "{\"latitude\":0,\"longitude\":0}", 201);
        }
        update("update db_debate.debate set scheduled_start = now() - interval '1 second' where id = ?", debateId);
        nudgeUntil("debate-lifecycle-trigger", () -> "EN_CURSO".equals(debateState(debateId)));
        JsonNode session = json(request("POST", debatePath + "/voting-sessions", token("mediator", false),
                "{\"durationMinutes\":5}", 201));
        UUID sessionId = UUID.fromString(session.path("id").asText());
        concurrentVotes(sessionId);
        assertEquals(1, scalar("select count(*) from db_voting.vote where session_id = ?", sessionId));
        try (Connection connection = dataSource.getConnection(); PreparedStatement insert = connection.prepareStatement(
                "insert into db_voting.vote (id, session_id, voter_sub, vote_type, target_user_sub, created_at) values (?, ?, ?, ?, ?, now())")) {
            insert.setObject(1, UUID.randomUUID()); insert.setObject(2, sessionId);
            insert.setString(3, "voter"); insert.setString(4, "DEBATTER"); insert.setString(5, "debater-b");
            SQLException duplicate = assertThrows(SQLException.class, insert::executeUpdate);
            assertEquals("23505", duplicate.getSQLState());
        }
        request("POST", debatePath + "/close", token("mediator", false), null, 204);
        request("POST", votingUrl + "/internal/sessions/" + sessionId + "/close", token("service", true), null, 204);
        assertEquals("FINALIZED", json(request("POST", votingUrl + "/internal/debates/" + debateId + "/tally",
                token("service", true), null, 200)).path("state").asText());
        request("POST", votingUrl + "/api/v1/votes/debates/" + debateId + "/mediator-rating",
                token("voter", false), "{\"rating\":4}", 201);
        update("update db_voting.vote_result set calculated_at = now() - interval '11 minutes' where debate_id = ?",
                debateId);
        nudgeUntil("debate-lifecycle-trigger", () -> scalarUnchecked(
                "select count(*) from db_debate.outbox_event where aggregate_id = ?", debateId) == 1);
        nudgeUntil("debate-outbox-trigger", () -> "FINALIZADO".equals(debateState(debateId)));
        assertEquals(1, scalar("select count(*) from db_user.applied_result where debate_id = ?", debateId));
        // El debate es casual: por regla acordada (docs/estado-implementacion.md) no modifica DQ/MQ pese a la calificación recibida.
        assertEquals(20, scalar("select s.mq_points from db_user.user_category_score s join db_user.user_profile u on u.id=s.user_id where u.keycloak_sub = 'mediator' and s.category_id = ?", categoryId));
        request("POST", votingUrl + "/api/v1/votes/debates/" + debateId + "/mediator-rating",
                token("late-rater", false), "{\"rating\":5}", 409);
        assertEquals(2, scalar("select count(*) from db_user.user_category_score s join db_user.user_profile u on u.id=s.user_id where u.keycloak_sub in ('debater-a','debater-b') and s.category_id=? and s.casual_debates_count=1", categoryId));
        String payload = textScalar("select payload::text from db_debate.outbox_event where aggregate_id = ?", debateId);
        JsonNode retry = json(request("POST", userUrl + "/internal/results/" + debateId, token("service", true), payload, 200));
        assertFalse(retry.path("applied").asBoolean());
        assertEquals(2, scalar("select count(*) from db_user.user_category_score s join db_user.user_profile u on u.id=s.user_id where u.keycloak_sub in ('debater-a','debater-b') and s.category_id=? and s.casual_debates_count=1", categoryId));
    }

    @Test @Order(4)
    void adminsAuthorizeGooglePlacesAndOnlyIdsAreStored() throws Exception {
        String body = "{\"googlePlaceId\":\"google-test-place\"}";
        request("POST", debateUrl + "/api/v1/places", token("regular-user", false), body, 403);
        String admin = tokenWithRole("admin", "admin");
        JsonNode created = json(request("POST", debateUrl + "/api/v1/places", admin, body, 201));
        UUID id = UUID.fromString(created.path("id").asText());
        assertEquals("Plaza de prueba", created.path("name").asText());
        assertEquals("GOOGLE_MAPS", created.path("source").asText());
        assertEquals("Fuente de prueba", created.path("attributions").get(0).path("provider").asText());
        assertEquals(1, scalar("select count(*) from db_debate.place where id=? and name is null and address is null and latitude is null and longitude is null", id));
        request("POST", debateUrl + "/api/v1/places", admin, body, 409);
        request("POST", debateUrl + "/api/v1/places", admin, "{\"googlePlaceId\":\"unknown\"}", 400);
        long categoryId = scalar("select min(id) from db_debate.category");
        Instant start = Instant.now().plusSeconds(3700);
        String create = JSON.writeValueAsString(Map.of("title", "Unavailable Google", "description", "test",
                "categoryId", categoryId, "placeId", id.toString(), "ranked", false,
                "scheduledStart", start.toString(), "scheduledEnd", start.plusSeconds(3600).toString(),
                "format", "PRESENCIAL"));
        googleAvailable.set(false);
        try {
            request("POST", debateUrl + "/api/v1/debates", token("debater-a", false), create, 503);
            assertEquals(0, scalar("select count(*) from db_debate.debate where title='Unavailable Google'"));
        } finally {
            googleAvailable.set(true);
        }
        JsonNode all = json(request("GET", debateUrl + "/api/v1/places", null, null, 200));
        assertTrue(java.util.stream.StreamSupport.stream(all.spliterator(), false)
                .anyMatch(place -> id.toString().equals(place.path("id").asText())
                        && "Plaza de prueba".equals(place.path("name").asText())));
    }

    private static void concurrentVotes(UUID sessionId) throws Exception {
        var gate = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> vote = () -> {
                gate.await();
                String body = "{\"sessionId\":\"" + sessionId
                        + "\",\"voteType\":\"DEBATTER\",\"targetUserSub\":\"debater-a\"}";
                return send("POST", votingUrl + "/api/v1/votes",
                        token("voter", false), body).statusCode();
            };
            var first = pool.submit(vote); var second = pool.submit(vote);
            gate.countDown();
            List<Integer> statuses = new ArrayList<>(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)));
            Collections.sort(statuses);
            assertEquals(List.of(201, 409), statuses);
        } finally { pool.shutdownNow(); }
    }

    private static void provision(String sub) throws Exception {
        request("GET", userUrl + "/api/v1/users/me", token(sub, false), null, 200);
    }

    private static void score(String sub, long category, int dq, int mq) throws Exception {
        update("insert into db_user.user_category_score (user_id,category_id,dq_points,mq_points,casual_debates_count,version) select id,?,?,?,0,0 from db_user.user_profile where keycloak_sub=?", category, dq, mq, sub);
    }

    private static long insertCategory() throws Exception {
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(
                "insert into db_debate.category(name,description,active) values ('Integration','test',true) returning id")) {
            try (ResultSet rs = s.executeQuery()) { rs.next(); return rs.getLong(1); }
        }
    }

    private static UUID insertPlace() throws Exception {
        UUID id = UUID.randomUUID();
        update("insert into db_debate.place(id,google_place_id,name,address,latitude,longitude,active) values (?,?,?,?,0,0,true)", id, "integration-place", "place", "address");
        return id;
    }

    private static String debateState(UUID id) {
        try { return textScalar("select state from db_debate.debate where id=?", id); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    private static void nudgeUntil(String trigger, BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) return;
            update("update db_debate.qrtz_triggers set next_fire_time=? where trigger_name=? and trigger_state='WAITING'", System.currentTimeMillis() - 1000, trigger);
            Thread.sleep(500);
        }
        fail("Timed out waiting for " + trigger + "; logs: " + ROOT.resolve("integration-tests/target/it-logs"));
    }

    private static long scalarUnchecked(String sql, Object... args) {
        try { return scalar(sql, args); } catch (Exception e) { throw new RuntimeException(e); }
    }
    private static long scalar(String sql, Object... args) throws Exception {
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            bind(s, args); try (ResultSet r = s.executeQuery()) { r.next(); return r.getLong(1); }
        }
    }
    private static String textScalar(String sql, Object... args) throws Exception {
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            bind(s, args); try (ResultSet r = s.executeQuery()) { r.next(); return r.getString(1); }
        }
    }
    private static void update(String sql, Object... args) throws Exception {
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            bind(s, args); s.executeUpdate();
        }
    }
    private static void bind(PreparedStatement statement, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
    }
    private static void execute(String sql) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) { s.execute(sql); }
    }

    private static void startIdentity() throws Exception {
        key = new RSAKeyGenerator(2048).keyID("integration-key").generate();
        identity = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        identity.createContext("/jwks", exchange -> {
            byte[] bytes = ("{\"keys\":[" + key.toPublicJWK().toJSONString() + "]}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        identity.createContext("/token", exchange -> {
            try {
                byte[] bytes = JSON.writeValueAsBytes(Map.of("access_token", token("service", true), "token_type", "Bearer", "expires_in", 300));
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                try (var output = exchange.getResponseBody()) { output.write(bytes); }
            } catch (Exception e) { throw new IOException(e); }
        });
        identity.createContext("/v1/places/", exchange -> {
            if (!googleAvailable.get()) {
                exchange.sendResponseHeaders(503, -1);
                exchange.close();
                return;
            }
            boolean valid = exchange.getRequestURI().getPath().endsWith("/google-test-place")
                    && "test-google-key".equals(exchange.getRequestHeaders().getFirst("X-Goog-Api-Key"));
            byte[] bytes = (valid ? """
                    {"id":"google-test-place","displayName":{"text":"Plaza de prueba"},
                     "formattedAddress":"Córdoba","location":{"latitude":-31.4,"longitude":-64.2},
                     "attributions":[{"provider":"Fuente de prueba","providerUri":"https://example.com"}]}
                    """ : "{}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(valid ? 200 : 404, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        identity.start();
    }

    private static String token(String sub, boolean service) throws Exception {
        return tokenWithRole(sub, service ? "service" : "user");
    }

    private static String tokenWithRole(String sub, String role) throws Exception {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject(sub)
                .issueTime(Date.from(now.minusSeconds(1))).expirationTime(Date.from(now.plusSeconds(900)))
                .claim("preferred_username", sub).claim("email", sub + "@example.test")
                .claim("email_verified", true).claim("azp", role.equals("service") ? "debate-service" : "integration-test")
                .claim("realm_access", Map.of("roles", List.of(role)))
                .build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static void launch(String name, String url) throws Exception {
        Path logs = ROOT.resolve("integration-tests/target/it-logs");
        Files.createDirectories(logs);
        String identityUrl = "http://127.0.0.1:" + identity.getAddress().getPort();
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx256m", "-jar", ROOT.resolve(name + "/target/" + name + "-" + System.getProperty("platform.version") + "-exec.jar").toString(),
                "--server.port=" + URI.create(url).getPort(),
                "--spring.datasource.url=" + postgres.getJdbcUrl("postgres", "postgres"),
                "--spring.datasource.username=postgres", "--spring.datasource.password=",
                "--spring.data.redis.host=127.0.0.1", "--spring.data.redis.port=" + redisPort,
                "--spring.jpa.hibernate.ddl-auto=validate",
                "--spring.flyway.enabled=false", // The test already applied the manual schema scripts.
                "--spring.security.oauth2.resourceserver.jwt.issuer-uri=" + ISSUER,
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=" + identityUrl + "/jwks",
                "--spring.quartz.properties.org.quartz.scheduler.idleWaitTime=1000",
                "--debate.user-service.base-url=" + userUrl,
                "--debate.voting-service.base-url=" + votingUrl,
                "--debate.google-places.base-url=" + identityUrl,
                "--debate.google-places.api-key=test-google-key",
                "--spring.security.oauth2.client.provider.keycloak.token-uri=" + identityUrl + "/token",
                "--spring.security.oauth2.client.registration.user-service.provider=keycloak",
                "--spring.security.oauth2.client.registration.user-service.client-id=integration-test",
                "--spring.security.oauth2.client.registration.user-service.authorization-grant-type=client_credentials",
                "--spring.security.oauth2.client.registration.user-service.client-secret=test-secret",
                "--spring.security.oauth2.client.registration.debate-service.provider=keycloak",
                "--spring.security.oauth2.client.registration.debate-service.client-id=integration-test",
                "--spring.security.oauth2.client.registration.debate-service.authorization-grant-type=client_credentials",
                "--spring.security.oauth2.client.registration.debate-service.client-secret=test-secret"));
        var process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(logs.resolve(name + ".log").toFile()).start();
        PROCESSES.put(name, process);
    }

    private static void ready(String name, String url) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
        while (System.nanoTime() < deadline) {
            if (!PROCESSES.get(name).isAlive()) fail(name + " terminated; see " + ROOT.resolve("integration-tests/target/it-logs/" + name + ".log"));
            try { if (send("GET", url, null, null).statusCode() < 500) return; }
            catch (IOException ignored) { }
            Thread.sleep(300);
        }
        fail(name + " did not start; see integration-tests/target/it-logs/" + name + ".log");
    }
    private static int availablePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) { return socket.getLocalPort(); }
    }

    private static HttpResponse<String> request(String method, String url, String token, String body, int status) throws Exception {
        var response = send(method, url, token, body);
        assertEquals(status, response.statusCode(), () -> method + " " + url + ": " + response.body());
        return response;
    }
    private static HttpResponse<String> send(String method, String url, String token, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15));
        if (token != null) builder.header("Authorization", "Bearer " + token).header("X-Account-Status", "ACTIVE");
        if (body != null) builder.header("Content-Type", "application/json");
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
    private static JsonNode json(HttpResponse<String> response) throws Exception { return JSON.readTree(response.body()); }
}
