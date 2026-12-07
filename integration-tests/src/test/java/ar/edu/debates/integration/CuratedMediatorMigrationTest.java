package ar.edu.debates.integration;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CuratedMediatorMigrationTest {
    @Test
    void createsTableAndPreservesLegacyAndExistingRegistrations() throws Exception {
        Path root = Path.of("..").toAbsolutePath().normalize();
        String migration = Files.readString(root.resolve("database/migrations/V11__curated_mediators.sql"));
        assertEquals(migration, Files.readString(root.resolve(
                "debate-service/src/main/resources/db/migration/V5__curated_mediators.sql")));
        try (var postgres = EmbeddedPostgres.start();
             var connection = postgres.getPostgresDatabase().getConnection();
             var sql = connection.createStatement()) {
            sql.execute(Files.readString(root.resolve("database/migrations/V1__initial.sql")));
            sql.execute(migration);
            sql.execute("INSERT INTO db_debate.curated_mediator(user_sub) VALUES ('already-present')");
            sql.execute("CREATE SCHEMA debate_service");
            sql.execute("CREATE TABLE debate_service.curated_mediator (user_sub varchar(200) PRIMARY KEY)");
            sql.execute("INSERT INTO debate_service.curated_mediator(user_sub) VALUES ('already-present'), ('legacy-user')");
            sql.execute(migration);
            sql.execute(migration);
            try (var row = sql.executeQuery("SELECT count(*), count(*) FILTER (WHERE user_sub='legacy-user') FROM db_debate.curated_mediator")) {
                assertTrue(row.next());
                assertEquals(2, row.getInt(1));
                assertEquals(1, row.getInt(2));
            }
            try (var row = sql.executeQuery("SELECT count(*) FROM debate_service.curated_mediator")) {
                assertTrue(row.next());
                assertEquals(2, row.getInt(1));
            }
        }
    }
}
