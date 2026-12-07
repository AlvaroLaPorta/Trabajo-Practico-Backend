package ar.edu.debates.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class LocalRealmServiceAccountsTest {
    @Test
    void localRealmAssignsTechnicalRoleOnlyToConfidentialServiceAccounts() throws Exception {
        var realm = new ObjectMapper().readTree(Files.readString(Path.of("..", "docker", "keycloak", "realm-cordoba-debates.json")));
        var expectedClients = Set.of("user-service", "debate-service", "voting-service", "api-gateway");
        var serviceClients = new HashSet<String>();
        for (JsonNode client : realm.path("clients")) {
            String id = client.path("clientId").asText();
            if (expectedClients.contains(id)) {
                serviceClients.add(id);
                assertTrue(client.path("enabled").asBoolean(), id);
                assertFalse(client.path("publicClient").asBoolean(), id);
                assertTrue(client.path("serviceAccountsEnabled").asBoolean(), id);
                assertFalse(client.path("directAccessGrantsEnabled").asBoolean(), id);
                assertFalse(client.path("standardFlowEnabled").asBoolean(), id);
            } else {
                assertFalse(client.path("serviceAccountsEnabled").asBoolean(), id);
            }
        }
        assertEquals(expectedClients, serviceClients);

        var accounts = new HashSet<String>();
        for (JsonNode user : realm.path("users")) {
            var roles = new HashSet<String>();
            user.path("realmRoles").forEach(role -> roles.add(role.asText()));
            if (user.hasNonNull("serviceAccountClientId")) {
                String client = user.path("serviceAccountClientId").asText();
                assertTrue(expectedClients.contains(client));
                assertTrue(accounts.add(client), "Cuenta técnica duplicada: " + client);
                assertTrue(user.path("enabled").asBoolean(), client);
                assertEquals(Set.of("service"), roles, client);
            } else {
                assertFalse(roles.contains("service"), "Una cuenta de usuario no debe tener el rol técnico");
            }
        }
        assertEquals(expectedClients, accounts);
        var realmRoles = new HashSet<String>();
        for (JsonNode role : realm.path("roles").path("realm")) {
            realmRoles.add(role.path("name").asText());
            if (Set.of("user", "admin").contains(role.path("name").asText())) {
                assertFalse(role.path("composite").asBoolean(), "Los roles de usuario no deben incluir indirectamente el rol técnico");
                assertFalse(role.hasNonNull("composites"), "Los roles de usuario no deben tener roles compuestos");
            }
        }
        assertTrue(realmRoles.containsAll(Set.of("user", "admin", "service")));
    }
}
