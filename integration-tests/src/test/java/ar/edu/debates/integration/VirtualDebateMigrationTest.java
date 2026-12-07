package ar.edu.debates.integration;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

class VirtualDebateMigrationTest {
    @Test
    void preservesExistingDebatesAndEnforcesVirtualFormatConstraints() throws Exception {
        Path root = Path.of("..").toAbsolutePath().normalize();
        try (var postgres = EmbeddedPostgres.start();
             var connection = postgres.getPostgresDatabase().getConnection();
             var sql = connection.createStatement()) {
            sql.execute(Files.readString(root.resolve("database/migrations/V1__initial.sql")));
            sql.execute("""
                    INSERT INTO db_debate.debate (id,title,category_id,place_id,creator_sub,creator_role,ranked,state,scheduled_start,created_at,updated_at)
                    VALUES ('00000000-0000-0000-0000-000000000101','Existing',1,'00000000-0000-0000-0000-000000000001','creator','DEBATTER',false,'SOLICITADO',now(),now(),now())
                    """);
            sql.execute(Files.readString(root.resolve("database/migrations/V5__virtual_debates.sql")));
            var curatedMediatorsMigration = Files.readString(root.resolve("database/migrations/V11__curated_mediators.sql"));
            sql.execute(curatedMediatorsMigration);
            sql.execute(curatedMediatorsMigration);
            sql.execute("INSERT INTO db_debate.curated_mediator (user_sub) VALUES ('mediator-1')");
            try (var row = sql.executeQuery("SELECT user_sub FROM db_debate.curated_mediator")) {
                assertTrue(row.next());
                assertEquals("mediator-1", row.getString(1));
            }
            try (var row = sql.executeQuery("SELECT debate_format, meeting_url FROM db_debate.debate")) {
                assertTrue(row.next());
                assertEquals("PRESENCIAL", row.getString(1));
                assertNull(row.getString(2));
            }
            sql.execute("""
                    INSERT INTO db_debate.debate (id,title,category_id,creator_sub,creator_role,ranked,state,scheduled_start,created_at,updated_at,debate_format,meeting_url)
                    VALUES ('00000000-0000-0000-0000-000000000102','Virtual',1,'creator','DEBATTER',false,'SOLICITADO',now(),now(),now(),'VIRTUAL','https://example.org/room')
                    """);
            assertThrows(SQLException.class, () -> sql.execute("""
                    INSERT INTO db_debate.debate (id,title,category_id,creator_sub,creator_role,ranked,state,scheduled_start,created_at,updated_at,debate_format,meeting_url)
                    VALUES ('00000000-0000-0000-0000-000000000103','Ranked virtual',1,'creator','DEBATTER',true,'SOLICITADO',now(),now(),now(),'VIRTUAL','https://example.org/room')
                    """));
        }
    }
}
