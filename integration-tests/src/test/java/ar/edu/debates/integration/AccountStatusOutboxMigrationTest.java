package ar.edu.debates.integration;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class AccountStatusOutboxMigrationTest {
    @Test
    void historyOffensesAndWithdrawalMigrationsPreserveExistingScores() throws Exception {
        Path root = Path.of("..").toAbsolutePath().normalize();
        try (var postgres = EmbeddedPostgres.start();
             var connection = postgres.getPostgresDatabase().getConnection();
             var sql = connection.createStatement()) {
            sql.execute(Files.readString(root.resolve("database/migrations/V1__initial.sql")));
            sql.execute(Files.readString(root.resolve("database/migrations/V7__pending_score_penalties.sql")));
            sql.execute("""
                    INSERT INTO db_user.user_profile(id,keycloak_sub,username,email,email_verified,account_status,created_at,updated_at)
                    VALUES ('00000000-0000-0000-0000-000000000101','sub','user','user@example.org',true,'ACTIVE',now(),now());
                    INSERT INTO db_user.user_category_score(user_id,category_id,dq_points,mq_points,casual_debates_count,version)
                    VALUES ('00000000-0000-0000-0000-000000000101',1,47,8,0,0)
                    """);
            sql.execute(Files.readString(root.resolve("database/migrations/V8__score_history.sql")));
            sql.execute(Files.readString(root.resolve("database/migrations/V9__offenses.sql")));
            sql.execute(Files.readString(root.resolve("database/migrations/V10__withdrawal_voting.sql")));
            try (var row = sql.executeQuery("SELECT dq_points,mq_points,baseline FROM db_user.user_score_history WHERE user_sub='sub' AND category_id=1")) {
                assertTrue(row.next());
                assertEquals(47, row.getInt(1));
                assertEquals(8, row.getInt(2));
                assertTrue(row.getBoolean(3));
            }
            String offense = """
                    INSERT INTO db_user.offense(id,debate_id,user_sub,category_id,role,kind,ranked,counts_for_escalation,stage_after,penalty_points,occurred_at)
                    VALUES ('00000000-0000-0000-0000-000000000102','00000000-0000-0000-0000-000000000103','sub',1,'DEBATER','ABSENCE',true,true,1,25,now())
                    """;
            sql.execute(offense);
            assertThrows(java.sql.SQLException.class, () -> sql.execute(offense.replace("000000000102", "000000000104")));
            try (var row = sql.executeQuery("""
                    SELECT table_schema, table_name, column_name
                    FROM information_schema.columns
                    WHERE (table_schema='db_debate' AND table_name='debate_participant' AND column_name='result_eligible')
                       OR (table_schema='db_voting' AND table_name='debate_snapshot_participant' AND column_name='active')
                       OR (table_schema='db_voting' AND table_name='debate_snapshot' AND column_name='cancelled')
                    """)) {
                int found = 0;
                while (row.next()) found++;
                assertEquals(3, found);
            }
        }
    }

    @Test
    void accountChangeAndOutboxEventCanCommitOrRollBackTogether() throws Exception {
        Path root = Path.of("..").toAbsolutePath().normalize();
        try (var postgres = EmbeddedPostgres.start();
             var connection = postgres.getPostgresDatabase().getConnection();
             var sql = connection.createStatement()) {
            sql.execute(Files.readString(root.resolve("database/migrations/V1__initial.sql")));
            sql.execute(Files.readString(root.resolve("database/migrations/V6__account_status_outbox.sql")));
            sql.execute(Files.readString(root.resolve("database/migrations/V7__pending_score_penalties.sql")));
            sql.execute("""
                    INSERT INTO db_user.user_profile(id,keycloak_sub,username,email,email_verified,account_status,created_at,updated_at)
                    VALUES ('00000000-0000-0000-0000-000000000101','sub','user','user@example.org',true,'ACTIVE',now(),now())
                    """);
            connection.setAutoCommit(false);
            sql.execute("UPDATE db_user.user_profile SET account_status='BANNED' WHERE keycloak_sub='sub'");
            sql.execute("""
                    INSERT INTO db_user.account_status_outbox(id,user_sub,status,occurred_at,next_attempt_at)
                    VALUES ('00000000-0000-0000-0000-000000000102','sub','BANNED',now(),now())
                    """);
            connection.rollback();
            try (var row = sql.executeQuery("SELECT account_status, (SELECT count(*) FROM db_user.account_status_outbox) FROM db_user.user_profile WHERE keycloak_sub='sub'")) {
                assertTrue(row.next());
                assertEquals("ACTIVE", row.getString(1));
                assertEquals(0, row.getInt(2));
            }
            sql.execute("UPDATE db_user.user_profile SET account_status='BANNED' WHERE keycloak_sub='sub'");
            sql.execute("""
                    INSERT INTO db_user.account_status_outbox(id,user_sub,status,occurred_at,next_attempt_at)
                    VALUES ('00000000-0000-0000-0000-000000000102','sub','BANNED',now(),now())
                    """);
            connection.commit();
            try (var row = sql.executeQuery("SELECT account_status, (SELECT count(*) FROM db_user.account_status_outbox) FROM db_user.user_profile WHERE keycloak_sub='sub'")) {
                assertTrue(row.next());
                assertEquals("BANNED", row.getString(1));
                assertEquals(1, row.getInt(2));
            }
            sql.execute("""
                    INSERT INTO db_user.user_category_score(user_id,category_id,dq_points,mq_points,casual_debates_count,version)
                    VALUES ('00000000-0000-0000-0000-000000000101',1,0,0,0,0)
                    """);
            try (var row = sql.executeQuery("SELECT pending_dq_penalty, pending_mq_penalty FROM db_user.user_category_score")) {
                assertTrue(row.next());
                assertEquals(0, row.getInt(1));
                assertEquals(0, row.getInt(2));
            }
            assertThrows(java.sql.SQLException.class, () -> sql.execute(
                    "UPDATE db_user.user_category_score SET pending_dq_penalty=-1"));
        }
    }
}
