package ar.edu.debates.integration;

import ar.edu.debates.user.feature.offenses.domain.Offense;
import ar.edu.debates.common.api.DebateOffense;
import ar.edu.debates.user.feature.offenses.repository.OffenseRepository;
import ar.edu.debates.user.feature.offenses.service.OffenseService;
import ar.edu.debates.user.feature.profile.domain.UserProfile;
import ar.edu.debates.user.feature.profile.repository.UserProfileRepository;
import ar.edu.debates.user.feature.profile.service.UserProfileService;
import ar.edu.debates.user.feature.scoring.domain.UserScoreHistory;
import ar.edu.debates.user.feature.scoring.repository.AppliedResultRepository;
import ar.edu.debates.user.feature.scoring.repository.UserCategoryScoreRepository;
import ar.edu.debates.user.feature.scoring.repository.UserScoreHistoryRepository;
import ar.edu.debates.user.feature.scoring.service.DebateResultCommand;
import ar.edu.debates.user.feature.scoring.service.UserScoringService;
import ar.edu.debates.user.shared.exception.ResultConflictException;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ReputationHistoryPostgresTest {
    @Test
    void verifiedEvidenceRecoversOldOffenseAndConcurrentWritesSeeCommittedScores() throws Exception {
        try (var postgres = EmbeddedPostgres.start()) {
            var db = postgres.getPostgresDatabase();
            var migrations = Path.of("../user-service/src/main/resources/db/migration-v2").toAbsolutePath();
            var configuration = Flyway.configure().dataSource(db).schemas("db_user").defaultSchema("db_user")
                    .locations("filesystem:" + migrations);
            configuration.target("4").load().migrate();
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(db);
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setPackagesToScan(UserProfile.class.getPackageName(), UserScoreHistory.class.getPackageName(),
                    Offense.class.getPackageName());
            factory.afterPropertiesSet();
            try {
                var entityManager = SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
                var repos = new JpaRepositoryFactory(entityManager);
                var tx = new TransactionTemplate(new JpaTransactionManager(factory.getObject()));
                var users = repos.getRepository(UserProfileRepository.class);
                var scores = repos.getRepository(UserCategoryScoreRepository.class);
                var history = repos.getRepository(UserScoreHistoryRepository.class);
                var scoring = new UserScoringService(repos.getRepository(AppliedResultRepository.class), users, scores, history);
                var sanctions = new OffenseService(repos.getRepository(OffenseRepository.class), users, scores,
                        history, mock(UserProfileService.class));
                tx.executeWithoutResult(status -> {
                    users.save(new UserProfile("a", "a", "a@example.org"));
                    users.save(new UserProfile("b", "b", "b@example.org"));
                });
                Instant old = Instant.now().minusSeconds(120).truncatedTo(ChronoUnit.SECONDS);
                configuration.target("latest").load().migrate();

                var legacy = offense(old, "LATE_WITHDRAWAL");
                assertThrows(ResultConflictException.class, () -> tx.execute(status -> sanctions.apply(legacy)));
                try (var connection = db.getConnection();
                     var insert = connection.prepareStatement("""
                             insert into db_user.offense_score_evidence
                               (user_sub, category_id, occurred_at, dq_points, ranked_debates_completed, source)
                             values (?, 1, ?, 0, 0, 'Fixture histórico')
                             """)) {
                    for (String sub : List.of("a", "b")) {
                        insert.setString(1, sub);
                        insert.setObject(2, old.atOffset(java.time.ZoneOffset.UTC));
                        insert.executeUpdate();
                    }
                }
                assertEquals(Boolean.TRUE, tx.execute(status -> sanctions.apply(legacy)));
                assertEquals(13, scores.findByUserKeycloakSubAndCategoryId("a", 1L).orElseThrow().getPendingDqPenalty());

                var result = new DebateResultCommand(UUID.randomUUID(), 1L, false, false, List.of(
                        new DebateResultCommand.ParticipantResult("b", 2),
                        new DebateResultCommand.ParticipantResult("a", 1)), null, null);
                var resultWritten = new CountDownLatch(1);
                var releaseResult = new CountDownLatch(1);
                var offenseStarted = new CountDownLatch(1);
                var threads = Executors.newFixedThreadPool(2);
                try {
                    var resultFuture = threads.submit(() -> tx.executeWithoutResult(status -> {
                        assertTrue(scoring.applyResult(result));
                        resultWritten.countDown();
                        await(releaseResult);
                    }));
                    await(resultWritten);
                    var next = offense(Instant.now().truncatedTo(ChronoUnit.MICROS), "ABSENCE");
                    var offenseFuture = threads.submit(() -> tx.execute(status -> {
                        offenseStarted.countDown();
                        return sanctions.apply(next);
                    }));
                    await(offenseStarted);
                    assertThrows(TimeoutException.class, () -> offenseFuture.get(150, TimeUnit.MILLISECONDS));
                    releaseResult.countDown();
                    resultFuture.get(5, TimeUnit.SECONDS);
                    assertTrue(offenseFuture.get(5, TimeUnit.SECONDS));
                } finally {
                    releaseResult.countDown();
                    threads.shutdownNow();
                }
                var score = scores.findByUserKeycloakSubAndCategoryId("a", 1L).orElseThrow();
                assertEquals(0, score.getDqPoints());
                assertEquals(12, score.getPendingDqPenalty()); // 24 points at DQ 12 vs 0, with 12 in balance.
            } finally {
                factory.destroy();
            }
        }
    }

    private static DebateOffense offense(Instant at, String kind) {
        return new DebateOffense(UUID.randomUUID(), "a", 1L, "DEBATER", kind, true, at, List.of("b", "a"));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
}
