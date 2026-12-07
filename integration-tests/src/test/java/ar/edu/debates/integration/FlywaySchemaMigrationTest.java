package ar.edu.debates.integration;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FlywaySchemaMigrationTest {
    private static final Path ROOT = Path.of("..").toAbsolutePath().normalize();
    private static final List<String> SERVICES = List.of("user", "debate", "voting");

    @Test
    void newFlywayChainsMatchManualInitializationAndRefuseUntrackedDatabases() throws Exception {
        try (var postgres = EmbeddedPostgres.start()) {
            var flywayDb = postgres.getPostgresDatabase();
            try (var connection = flywayDb.getConnection(); var sql = connection.createStatement()) {
                sql.execute("CREATE DATABASE manual_init");
            }
            var manualDb = postgres.getDatabase("postgres", "manual_init");
            initializeManually(manualDb);

            for (var service : SERVICES) {
                var flyway = flyway(flywayDb, service);
                assertTrue(flyway.migrate().migrationsExecuted > 0);
                assertEquals(0, flyway.migrate().migrationsExecuted, "Migrar dos veces debe ser seguro");
                var schema = "db_" + service;
                assertEquals(schemaObjects(manualDb, schema), schemaObjects(flywayDb, schema), schema);
                assertThrows(FlywayException.class, () -> flyway(manualDb, service).migrate(),
                        "Una base con tablas y sin historial no debe adoptarse automáticamente");
            }
        }
    }

    @Test
    void upgradesPreviousFlywayVersionsWithoutLosingData() throws Exception {
        try (var postgres = EmbeddedPostgres.start()) {
            var db = postgres.getPostgresDatabase();
            for (var service : SERVICES) flywayConfiguration(db, service).target("2").load().migrate();
            try (var connection = db.getConnection(); var sql = connection.createStatement()) {
                sql.execute("""
                    INSERT INTO db_user.user_profile
                      (id,keycloak_sub,username,email,email_verified,account_status,ranked_debates_completed,created_at,updated_at)
                    VALUES ('00000000-0000-0000-0000-000000000010','user-1','user-1','u@example.test',true,'ACTIVE',3,now(),now());
                    INSERT INTO db_user.user_category_score (user_id,category_id,dq_points,mq_points,casual_debates_count,version)
                    VALUES ('00000000-0000-0000-0000-000000000010',1,25,12,2,0);
                    INSERT INTO db_debate.debate (id,title,category_id,place_id,creator_sub,creator_role,ranked,state,scheduled_start,created_at,updated_at)
                    VALUES ('00000000-0000-0000-0000-000000000020','Test',1,'00000000-0000-0000-0000-000000000001','user-1','DEBATTER',false,'SOLICITADO',now(),now(),now());
                    INSERT INTO db_debate.debate_participant (debate_id,user_sub,queue_status,queue_position,joined_at)
                    VALUES ('00000000-0000-0000-0000-000000000020','user-1','ACCEPTED',1,now());
                    INSERT INTO db_voting.debate_snapshot (id,debate_id,category_id,title,scheduled_start,captured_at)
                    VALUES ('00000000-0000-0000-0000-000000000030','00000000-0000-0000-0000-000000000020',1,'Test',now(),now());
                    INSERT INTO db_voting.debate_snapshot_participant (id,snapshot_id,user_sub,participant_role)
                    VALUES ('00000000-0000-0000-0000-000000000040','00000000-0000-0000-0000-000000000030','user-1','DEBATTER');
                    CREATE SCHEMA debate_service;
                    CREATE TABLE debate_service.curated_mediator (user_sub varchar(200) PRIMARY KEY);
                    INSERT INTO debate_service.curated_mediator VALUES ('mediator-1');
                    """);
            }
            for (var service : SERVICES) flyway(db, service).migrate();
            try (var connection = db.getConnection(); var sql = connection.createStatement()) {
                assertEquals(1, count(sql, "SELECT count(*) FROM db_user.user_score_history WHERE user_sub='user-1' AND category_id=1 AND dq_points=25 AND mq_points=12 AND baseline"));
                assertEquals(1, count(sql, "SELECT count(*) FROM db_debate.debate WHERE title='Test' AND debate_format='PRESENCIAL'"));
                assertEquals(1, count(sql, "SELECT count(*) FROM db_debate.debate_participant WHERE user_sub='user-1' AND result_eligible"));
                assertEquals(1, count(sql, "SELECT count(*) FROM db_debate.curated_mediator WHERE user_sub='mediator-1'"));
                assertEquals(1, count(sql, "SELECT count(*) FROM db_voting.debate_snapshot_participant WHERE user_sub='user-1' AND active"));
            }
        }
    }

    private static int count(java.sql.Statement statement, String query) throws Exception {
        try (var rows = statement.executeQuery(query)) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
    }

    private static Flyway flyway(DataSource db, String service) {
        return flywayConfiguration(db, service).load();
    }

    private static org.flywaydb.core.api.configuration.FluentConfiguration flywayConfiguration(DataSource db, String service) {
        return Flyway.configure().dataSource(db)
                .schemas("db_" + service).defaultSchema("db_" + service)
                .locations("filesystem:" + ROOT.resolve(service + "-service/src/main/resources/db/migration-v2"));
    }

    private static void initializeManually(DataSource db) throws Exception {
        var scripts = new ArrayList<>(List.of("database/migrations/V1__initial.sql"));
        for (var service : SERVICES) scripts.add(service + "-service/src/main/resources/db/manual/quartz_postgres.sql");
        scripts.addAll(List.of("database/migrations/V5__virtual_debates.sql",
                "database/migrations/V6__account_status_outbox.sql", "database/migrations/V7__pending_score_penalties.sql",
                "database/migrations/V8__score_history.sql", "database/migrations/V9__offenses.sql",
                "database/migrations/V10__withdrawal_voting.sql", "database/migrations/V11__curated_mediators.sql",
                "database/migrations/V12__reputation_reconciliation.sql"));
        try (Connection connection = db.getConnection(); var statement = connection.createStatement()) {
            for (var script : scripts) statement.execute(Files.readString(ROOT.resolve(script)));
        }
    }

    private static List<String> schemaObjects(DataSource db, String schema) throws Exception {
        String query = """
                SELECT 'column|' || c.table_name || '|' || c.ordinal_position || '|' || c.column_name || '|' ||
                       c.data_type || '|' || coalesce(c.character_maximum_length::text, '') || '|' ||
                       coalesce(c.numeric_precision::text, '') || '|' || coalesce(c.numeric_scale::text, '') || '|' ||
                       c.is_nullable || '|' || coalesce(c.column_default, '') || '|' || c.is_identity
                FROM information_schema.columns c WHERE c.table_schema = ? AND c.table_name <> 'flyway_schema_history'
                UNION ALL
                SELECT 'constraint|' || t.relname || '|' || con.conname || '|' || pg_get_constraintdef(con.oid)
                FROM pg_constraint con JOIN pg_class t ON t.oid = con.conrelid
                JOIN pg_namespace n ON n.oid = t.relnamespace
                WHERE n.nspname = ? AND t.relname <> 'flyway_schema_history'
                UNION ALL
                SELECT 'index|' || tablename || '|' || indexname || '|' || indexdef
                FROM pg_indexes WHERE schemaname = ? AND tablename <> 'flyway_schema_history'
                ORDER BY 1
                """;
        var objects = new ArrayList<String>();
        try (var connection = db.getConnection(); var statement = connection.prepareStatement(query)) {
            for (int i = 1; i <= 3; i++) statement.setString(i, schema);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) objects.add(rows.getString(1));
            }
        }
        return objects;
    }
}
