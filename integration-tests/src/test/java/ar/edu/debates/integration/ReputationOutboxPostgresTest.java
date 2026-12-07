package ar.edu.debates.integration;

import ar.edu.debates.debate.feature.outbox.domain.DebateOutboxEvent;
import ar.edu.debates.debate.feature.outbox.domain.OutboxStatus;
import ar.edu.debates.debate.feature.outbox.repository.DebateOutboxEventRepository;
import ar.edu.debates.debate.feature.outbox.service.VotingWithdrawalOutbox;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ReputationOutboxPostgresTest {
    private static final Instant AT = Instant.parse("2026-11-25T12:00:00Z");

    @Test
    void pendingWithdrawalsAreAtomicAndEarlierSanctionsBlockRelatedResults() throws Exception {
        try (var postgres = EmbeddedPostgres.start()) {
            var db = postgres.getPostgresDatabase();
            var migrations = Path.of("../debate-service/src/main/resources/db/migration-v2").toAbsolutePath();
            Flyway.configure().dataSource(db).schemas("db_debate").defaultSchema("db_debate")
                    .locations("filesystem:" + migrations).load().migrate();
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(db);
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setPackagesToScan(DebateOutboxEvent.class.getPackageName());
            factory.afterPropertiesSet();
            try {
                var entityManager = SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
                var facade = new JpaRepositoryFactory(entityManager).getRepository(DebateOutboxEventRepository.class);
                var tx = new TransactionTemplate(new JpaTransactionManager(factory.getObject()));
                var voting = new VotingWithdrawalOutbox(facade, new ObjectMapper());
                UUID debateId = UUID.randomUUID();
                tx.executeWithoutResult(status -> {
                    voting.withdraw(debateId, "a", AT);
                    status.setRollbackOnly();
                });
                assertFalse(pendingWithdrawal(facade, debateId));
                tx.executeWithoutResult(status -> voting.withdraw(debateId, "a", AT));
                assertTrue(pendingWithdrawal(facade, debateId));

                UUID firstDebate = UUID.fromString("00000000-0000-0000-0000-000000000001");
                UUID secondDebate = UUID.fromString("00000000-0000-0000-0000-000000000002");
                tx.executeWithoutResult(status -> {
                    var later = facade.save(offense(secondDebate, AT));
                    var older = facade.save(offense(firstDebate, AT));
                    var result = facade.save(new DebateOutboxEvent(debateId, "DEBATE_RESULT", """
                            {"casual":false,"participants":[{"userSub":"a"},{"userSub":"b"}]}
                            """, AT.plusSeconds(1)));
                    assertFalse(facade.existsEarlierUndeliveredOffense(older.getId()));
                    assertTrue(facade.existsEarlierUndeliveredOffense(later.getId()));
                    assertTrue(facade.existsEarlierReputationEvent(
                            result.getId(), debateId, result.getCreatedAt(), List.of("a", "b")));
                    assertFalse(facade.existsEarlierReputationEvent(
                            result.getId(), debateId, result.getCreatedAt(), List.of("other")));
                    older.markDelivered(AT.plusSeconds(1));
                    assertFalse(facade.existsEarlierUndeliveredOffense(later.getId()));
                    assertTrue(facade.existsEarlierReputationEvent(
                            result.getId(), debateId, result.getCreatedAt(), List.of("a", "b")));
                    later.markDelivered(AT.plusSeconds(2));
                    assertFalse(facade.existsEarlierReputationEvent(
                            result.getId(), debateId, result.getCreatedAt(), List.of("a", "b")));
                    assertTrue(facade.existsEarlierReputationEvent(
                            UUID.randomUUID(), UUID.randomUUID(), AT.plusSeconds(2), List.of("b")));
                });
            } finally {
                factory.destroy();
            }
        }
    }

    private static DebateOutboxEvent offense(UUID debateId, Instant at) {
        return new DebateOutboxEvent(debateId, "OFFENSE", """
                {"userSub":"a","role":"DEBATER","ranked":true,"occurredAt":"%s"}
                """.formatted(at), at);
    }

    private static boolean pendingWithdrawal(DebateOutboxEventRepository events, UUID debateId) {
        return events.existsByAggregateIdAndEventTypeAndStatusNot(
                debateId, VotingWithdrawalOutbox.WITHDRAW, OutboxStatus.DELIVERED);
    }
}
