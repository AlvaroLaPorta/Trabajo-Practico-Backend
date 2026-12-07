package ar.edu.debates.scripts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.core.JsonGenerator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Genera los archivos de Postman a partir de las solicitudes y actores del proyecto. */
public final class BuildPostmanCollection {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String BASE = "{{base_url}}";
    private static final String DEBATE = BASE + "/api/v1/debates/{{debate_id}}";
    private static final String VOTES = BASE + "/api/v1/votes";
    private static final List<Actor> ACTORS = List.of(
            new Actor("administrador", "admin", "local-admin", "Admin-local-2026!"),
            new Actor("creador", "debater", "debater-one", "Debater-local-2026!"),
            new Actor("segundo debatiente", "second_debater", "debater-two", "Debater-local-2026!"),
            new Actor("mediador", "mediator", "mediator-one", "Mediator-local-2026!"),
            new Actor("votante", "voter", "voter-one", "Voter-local-2026!"));

    private BuildPostmanCollection() { }

    public static void main(String[] args) throws IOException {
        Path root = args.length == 0 ? findProjectRoot() : Path.of(args[0]).toAbsolutePath().normalize();
        Path environmentPath = root.resolve("postman/environments/local.postman_environment.json");
        ObjectNode environment = (ObjectNode) JSON.readTree(Files.readString(environmentPath, StandardCharsets.UTF_8));
        ObjectNode collection = collection();
        updateEnvironment(environment);
        writeJson(root.resolve("postman/collections/debate-platform.postman_collection.json"), collection);
        writeJson(environmentPath, environment);
    }

    private static Path findProjectRoot() throws IOException {
        Path dir = Path.of("").toAbsolutePath().normalize();
        while (dir != null) {
            if (Files.isRegularFile(dir.resolve("postman/environments/local.postman_environment.json"))) return dir;
            dir = dir.getParent();
        }
        throw new IOException("No se encontró el proyecto; ejecutá el comando desde su carpeta raíz");
    }

    private static ObjectNode collection() {
        ArrayNode auth = JSON.createArrayNode();
        for (Actor actor : ACTORS) {
            ObjectNode item = request("Token - " + actor.label(), "POST",
                    "{{keycloak_url}}/realms/cordoba-debates/protocol/openid-connect/token",
                    null, null, "Repetir al vencer el token, especialmente después de las esperas de Quartz.", null);
            ObjectNode req = (ObjectNode) item.get("request");
            req.set("header", JSON.createArrayNode().add(object("key", "Content-Type", "value", "application/x-www-form-urlencoded")));
            ObjectNode body = JSON.createObjectNode().put("mode", "urlencoded");
            body.set("urlencoded", JSON.createArrayNode()
                    .add(object("key", "grant_type", "value", "password"))
                    .add(object("key", "client_id", "value", "debate-platform-postman"))
                    .add(object("key", "username", "value", variable(actor.slot() + "_username")))
                    .add(object("key", "password", "value", variable(actor.slot() + "_password"))));
            req.set("body", body);
            addEvent(item, "test", List.of(
                    "pm.environment.unset('" + actor.slot() + "_token');",
                    "pm.environment.unset('" + actor.slot() + "_sub');",
                    "pm.test('token emitido', () => pm.response.to.have.status(200));",
                    "if (pm.response.code === 200) {",
                    "  const token = pm.response.json().access_token;",
                    "  pm.test('token presente', () => pm.expect(token).to.be.a('string').and.not.empty);",
                    "  if (token) {",
                    "    const payload = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')));",
                    "    pm.environment.set('" + actor.slot() + "_token', token);",
                    "    pm.environment.set('" + actor.slot() + "_sub', payload.sub);",
                    "  }",
                    "}"));
            auth.add(item);
        }
        auth.add(request("Sin token: acceso protegido rechazado", "GET", BASE + "/api/v1/users/me", null, null, "", status(401)));

        ArrayNode profiles = JSON.createArrayNode();
        for (Actor actor : ACTORS) {
            profiles.add(request("Provisionar perfil - " + actor.label(), "GET", BASE + "/api/v1/users/me",
                    actor.slot() + "_token", null, "Crea el perfil si falta y publica su estado en Redis.", status(200)));
        }

        ArrayNode setup = JSON.createArrayNode()
                .add(request("Listar categorías", "GET", BASE + "/api/v1/categories", null, null, "", status(200)))
                .add(request("Listar lugares", "GET", BASE + "/api/v1/places", null, null, "", status(200)))
                .add(request("Ruta con OSRM", "GET", BASE + "/api/v1/distance?originLatitude=-31.4135&originLongitude=-64.18105&destinationLatitude=-31.416700&destinationLongitude=-64.183300",
                        null, null, "Requiere OSRM preparado y en ejecución.", status(200)))
                .add(request("Sin rol admin: habilitar mediador rechazado", "PUT", BASE + "/api/v1/mediators/curated/{{mediator_sub}}",
                        "debater_token", null, "Verifica que solo un administrador puede habilitar mediadores.", status(403)))
                .add(request("Habilitar mediador (admin)", "PUT", BASE + "/api/v1/mediators/curated/{{mediator_sub}}",
                        "admin_token", null, "Necesario antes de configurar disponibilidad.", status(204)))
                .add(request("Listar mediadores habilitados (admin)", "GET", BASE + "/api/v1/mediators/curated", "admin_token", null, "", status(200)));
        ObjectNode availability = request("Configurar disponibilidad del mediador", "PUT", BASE + "/api/v1/mediators/me/availability",
                "mediator_token", "{\"intervals\":[{\"availableFrom\":\"{{availability_from}}\",\"availableUntil\":\"{{availability_until}}\"}]}",
                "Reemplaza la disponibilidad previa del mediador de prueba. Ejecutar antes de crear la sala.", status(200));
        addEvent(availability, "prerequest", List.of(
                "pm.environment.set('availability_from', new Date(Date.now() - 60 * 1000).toISOString());",
                "pm.environment.set('availability_until', new Date(Date.now() + 6 * 60 * 60 * 1000).toISOString());"));
        setup.add(availability)
                .add(request("Listar mediadores disponibles", "GET", BASE + "/api/v1/mediators", null, null, "", status(200)))
                .add(request("Autorizar lugar externo (opcional)", "POST", BASE + "/api/v1/places", "admin_token",
                        "{\"googlePlaceId\":\"{{google_place_id}}\"}", "Opcional: requiere GOOGLE_MAPS_API_KEY y Places API habilitada.", status(201)));

        String createScript = """
                pm.test('sala creada', () => pm.response.to.have.status(201));
                if (pm.response.code === 201) {
                  const debate = pm.response.json();
                  pm.test('tiene ID y estado inicial SOLICITADO', () => {
                    pm.expect(debate.id).to.be.a('string').and.not.empty;
                    pm.expect(debate.state).to.eql('SOLICITADO');
                  });
                  if (debate.id) pm.environment.set('debate_id', debate.id);
                }
                """;
        List<String> timing = List.of(
                "pm.environment.unset('debate_id');",
                "pm.environment.unset('session_id');",
                "pm.environment.set('scheduled_start', new Date(Date.now() + 65 * 60 * 1000).toISOString());",
                "pm.environment.set('scheduled_end', new Date(Date.now() + 125 * 60 * 1000).toISOString());");
        ObjectNode create = request("Crear debate presencial casual", "POST", BASE + "/api/v1/debates", "debater_token",
                "{\"title\":\"Debate Postman\",\"description\":\"Prueba local\",\"categoryId\":{{category_id}},\"placeId\":\"{{place_id}}\",\"ranked\":false,\"scheduledStart\":\"{{scheduled_start}}\",\"scheduledEnd\":\"{{scheduled_end}}\"}",
                "Inicia en aproximadamente 65 minutos. Ejecutar la alternativa virtual en su lugar, no junto con ella.", createScript);
        addEvent(create, "prerequest", timing);
        ObjectNode virtual = request("Crear debate virtual casual (alternativa)", "POST", BASE + "/api/v1/debates", "debater_token",
                "{\"title\":\"Debate virtual\",\"categoryId\":{{category_id}},\"ranked\":false,\"format\":\"VIRTUAL\",\"meetingUrl\":\"https://example.org/room\",\"scheduledStart\":\"{{scheduled_start}}\",\"scheduledEnd\":\"{{scheduled_end}}\"}",
                "Alternativa al presencial; reemplaza debate_id. Ambos compiten por los mismos horarios y actores.", createScript);
        addEvent(virtual, "prerequest", timing);
        String details = "pm.test('detalle disponible', () => pm.response.to.have.status(200));";
        String programado = details + "\nif (pm.response.code === 200) pm.test('estado PROGRAMADO; volver a consultar si aún no llegó T-30', () => pm.expect(pm.response.json().debate.state).to.eql('PROGRAMADO'));";
        String assigned = details + "\nif (pm.response.code === 200) pm.test('mediador de prueba asignado', () => pm.expect(pm.response.json().debate.mediatorSub).to.eql(pm.environment.get('mediator_sub')));";
        ArrayNode debate = JSON.createArrayNode().add(create)
                .add(request("Inscribir segundo debatiente", "POST", DEBATE + "/join", "second_debater_token", null,
                        "Ejecutar antes de T-30.", status(201)))
                .add(request("Inscripción duplicada rechazada", "POST", DEBATE + "/join", "second_debater_token", null, "", status(409)))
                .add(request("Definir postura del creador", "PUT", DEBATE + "/stance", "debater_token",
                        "{\"posture\":\"La inversión pública debe priorizar educación.\"}", "", status(200)))
                .add(request("Consultar asignación del mediador", "GET", DEBATE, null, null,
                        "Quartz intenta asignarlo cada 30 segundos; volver a consultar hasta obtener el mediador de prueba.", assigned))
                .add(request("Esperar PROGRAMADO", "GET", DEBATE, null, null,
                        "Quartz programa desde T-30 si hay mediador y dos debatientes. Repetir hasta que la prueba pase.", programado));

        ArrayNode checkin = JSON.createArrayNode()
                .add(request("Inscribir votante", "PUT", VOTES + "/debates/{{debate_id}}/subscription", "voter_token", "{\"role\":\"VOTER\"}",
                        "Solo después de PROGRAMADO, cuando existe el snapshot en Voting.", status(200)));
        for (String[] actor : new String[][]{{"mediador", "mediator_sub"}, {"creador", "debater_sub"}, {"segundo debatiente", "second_debater_sub"}}) {
            checkin.add(request("Asistencia manual - " + actor[0], "POST", DEBATE + "/check-in/manual", "mediator_token",
                    "{\"attendeeSub\":\"{{" + actor[1] + "}}\"}", "El mediador asignado registra la asistencia; disponible en PROGRAMADO hasta T+5.", status(201)));
        }
        checkin.add(request("Esperar EN_CURSO", "GET", DEBATE, null, null,
                "Después de T y de registrar todas las asistencias, esperar a Quartz. Renovar tokens vencidos.",
                details + "\nif (pm.response.code === 200) pm.test('estado EN_CURSO', () => pm.expect(pm.response.json().debate.state).to.eql('EN_CURSO'));"));

        String baseline = """
                pm.environment.unset('casual_count_before');
                pm.test('perfil público disponible', () => pm.response.to.have.status(200));
                if (pm.response.code === 200) {
                  const scores = pm.response.json().scores || [];
                  const score = scores.find(s => String(s.categoryId) === String(pm.environment.get('category_id')));
                  pm.environment.set('casual_count_before', String(score ? score.casualDebatesCount : 0));
                }
                """;
        ObjectNode openSession = request("Abrir sesión de votación", "POST", DEBATE + "/voting-sessions", "mediator_token", "{\"durationMinutes\":2}",
                "Solo en EN_CURSO. La sesión cierra automáticamente después de dos minutos.",
                "pm.test('sesión abierta', () => pm.response.to.have.status(201));\nif (pm.response.code === 201) { const id = pm.response.json().id; pm.test('ID de sesión presente', () => pm.expect(id).to.be.a('string').and.not.empty); if (id) pm.environment.set('session_id', id); }");
        addEvent(openSession, "prerequest", List.of("pm.environment.unset('session_id');"));
        String vote = "{\"sessionId\":\"{{session_id}}\",\"voteType\":\"DEBATTER\",\"targetUserSub\":\"{{second_debater_sub}}\"}";
        ArrayNode voting = JSON.createArrayNode()
                .add(request("Guardar cantidad casual inicial del creador", "GET", BASE + "/api/v1/users/{{debater_username}}", null, null,
                        "Guardar antes de finalizar para poder comprobar el resultado aplicado.", baseline))
                .add(openSession)
                .add(request("Votar al segundo debatiente", "POST", VOTES, "voter_token", vote, "", status(201)))
                .add(request("Voto duplicado rechazado", "POST", VOTES, "voter_token", vote, "Ejecutar antes de que venza la sesión.", status(409)))
                .add(request("Votar al mediador", "POST", VOTES, "voter_token", "{\"sessionId\":\"{{session_id}}\",\"voteType\":\"MEDIATOR\",\"targetUserSub\":\"{{mediator_sub}}\"}", "", status(201)))
                .add(request("Calificar al mediador", "POST", VOTES + "/debates/{{debate_id}}/mediator-rating", "voter_token", "{\"rating\":5}",
                        "Calificar antes del cierre y de la consolidación del resultado.", status(201)))
                .add(request("Cerrar discusión", "POST", DEBATE + "/close", "mediator_token", null,
                        "Después de votar y calificar. Quartz espera el vencimiento de la sesión para consolidar.", status(204)))
                .add(request("Esperar resultado aplicado", "GET", DEBATE, null, null,
                        "Repetir hasta FINALIZADO: Voting cierra la sesión, Debate consolida y User aplica el resultado. Si hubo empate puede abrirse muerte súbita.",
                        details + "\nif (pm.response.code === 200) pm.test('resultado aplicado: FINALIZADO', () => pm.expect(pm.response.json().debate.state).to.eql('FINALIZADO'));"))
                .add(request("Comprobar resultado en perfil del creador", "GET", BASE + "/api/v1/users/{{debater_username}}", null, null,
                        "Tras FINALIZADO, verifica que el contador casual aumentó respecto del valor inicial guardado.",
                        """
                        pm.test('perfil disponible', () => pm.response.to.have.status(200));
                        if (pm.response.code === 200) {
                          const before = pm.environment.get('casual_count_before');
                          const score = (pm.response.json().scores || []).find(s => String(s.categoryId) === String(pm.environment.get('category_id')));
                          pm.test('resultado casual aplicado', () => {
                            pm.expect(before, 'ejecutar primero Guardar cantidad casual inicial').to.not.be.oneOf([undefined, null, '']);
                            pm.expect(score, 'puntaje de la categoría').to.exist;
                            pm.expect(score.casualDebatesCount).to.eql(Number(before) + 1);
                          });
                        }
                        """));

        ObjectNode virtualRanked = request("Rechazar virtual rankeado", "POST", BASE + "/api/v1/debates", "debater_token",
                "{\"title\":\"Virtual rankeado\",\"categoryId\":{{category_id}},\"ranked\":true,\"format\":\"VIRTUAL\",\"meetingUrl\":\"https://example.org/room\",\"scheduledStart\":\"{{invalid_scheduled_start}}\",\"scheduledEnd\":\"{{invalid_scheduled_end}}\"}",
                "La solicitud inválida usa sus propias fechas y no modifica el ID ni el horario del debate activo.", status(400));
        addEvent(virtualRanked, "prerequest", List.of(
                "pm.environment.set('invalid_scheduled_start', new Date(Date.now() + 65 * 60 * 1000).toISOString());",
                "pm.environment.set('invalid_scheduled_end', new Date(Date.now() + 125 * 60 * 1000).toISOString());"));
        ArrayNode optional = JSON.createArrayNode().add(virtual).add(virtualRanked);

        ObjectNode result = JSON.createObjectNode();
        result.set("info", object("_postman_id", "b87d0f10-6aa5-456f-9314-172c844684bd", "name", "Plataforma de debates — TPI",
                "description", "Ejecutar manualmente por etapas con el entorno local seleccionado. El ciclo requiere esperar T-30, T y Quartz; renovar tokens tras las esperas. Elegir solo un tipo de creación. Leer postman/README.md.",
                "schema", "https://schema.getpostman.com/json/collection/v2.1.0/collection.json"));
        result.set("item", JSON.createArrayNode().add(folder("1. Autenticación", auth)).add(folder("2. Perfiles", profiles))
                .add(folder("3. Preparación", setup)).add(folder("4. Crear y programar", debate))
                .add(folder("5. Audiencia y asistencia", checkin)).add(folder("6. Votación y resultado", voting))
                .add(folder("7. Alternativa virtual", optional)));
        result.set("variable", JSON.createArrayNode());
        return result;
    }

    private static String status(int code) {
        return "pm.test('HTTP " + code + "', () => pm.response.to.have.status(" + code + "));";
    }

    private static void addEvent(ObjectNode item, String listen, List<String> lines) {
        ArrayNode itemEvents = item.has("event") ? (ArrayNode) item.get("event") : item.putArray("event");
        itemEvents.add(events(listen, lines).get(0));
    }

    private static ObjectNode request(String name, String method, String url) {
        return request(name, method, url, null, null, "", null);
    }

    private static ObjectNode request(String name, String method, String url, String token, String body, String description, String test) {
        ObjectNode item = JSON.createObjectNode().put("name", name);
        ObjectNode request = JSON.createObjectNode().put("method", method);
        request.set("header", JSON.createArrayNode());
        request.put("url", url);
        if (token != null && !token.isEmpty()) {
            ObjectNode auth = JSON.createObjectNode().put("type", "bearer");
            auth.set("bearer", JSON.createArrayNode().add(object("key", "token", "value", variable(token), "type", "string")));
            request.set("auth", auth);
        }
        if (body != null) {
            request.set("header", JSON.createArrayNode().add(object("key", "Content-Type", "value", "application/json")));
            ObjectNode bodyNode = JSON.createObjectNode().put("mode", "raw").put("raw", body);
            ObjectNode options = JSON.createObjectNode();
            options.set("raw", object("language", "json"));
            bodyNode.set("options", options);
            request.set("body", bodyNode);
        }
        if (description != null && !description.isEmpty()) request.put("description", description);
        item.set("request", request);
        if (test != null && !test.isEmpty()) item.set("event", events("test", test.lines().toList()));
        return item;
    }

    private static ArrayNode events(String listen, List<String> lines) {
        ArrayNode exec = JSON.createArrayNode();
        lines.forEach(exec::add);
        ObjectNode script = JSON.createObjectNode().put("type", "text/javascript");
        script.set("exec", exec);
        ObjectNode event = JSON.createObjectNode().put("listen", listen);
        event.set("script", script);
        return JSON.createArrayNode().add(event);
    }

    private static ObjectNode folder(String name, ArrayNode items) {
        ObjectNode folder = JSON.createObjectNode().put("name", name);
        folder.set("item", items);
        return folder;
    }

    private static ObjectNode object(String... values) {
        ObjectNode result = JSON.createObjectNode();
        for (int i = 0; i < values.length; i += 2) result.put(values[i], values[i + 1]);
        return result;
    }

    private static String variable(String key) { return "{{" + key + "}}"; }

    private static void updateEnvironment(ObjectNode environment) {
        ArrayNode values = JSON.createArrayNode();
        environmentValue(values, "base_url", "http://localhost:8080", false);
        environmentValue(values, "keycloak_url", "http://localhost:8180", false);
        environmentValue(values, "place_id", "00000000-0000-0000-0000-000000000001", false);
        environmentValue(values, "category_id", "1", false);
        environmentValue(values, "google_place_id", "ChIJ...", false);
        for (String key : List.of("debate_id", "session_id", "availability_from", "availability_until",
                "scheduled_start", "scheduled_end", "invalid_scheduled_start", "invalid_scheduled_end", "casual_count_before")) {
            environmentValue(values, key, "", false);
        }
        for (Actor actor : ACTORS) {
            environmentValue(values, actor.slot() + "_username", actor.username(), false);
            environmentValue(values, actor.slot() + "_password", actor.password(), true);
            environmentValue(values, actor.slot() + "_token", "", true);
            environmentValue(values, actor.slot() + "_sub", "", false);
        }
        environment.set("values", values);
        environment.put("_postman_exported_using", "Postman/11");
    }

    private static void environmentValue(ArrayNode values, String key, String value, boolean secret) {
        values.add(object("key", key, "value", value, "type", secret ? "secret" : "default").put("enabled", true));
    }

    private static void writeJson(Path path, ObjectNode node) throws IOException {
        Files.writeString(path, JSON.writer(new PostmanPrettyPrinter()).writeValueAsString(node) + "\n", StandardCharsets.UTF_8);
    }

    private static final class PostmanPrettyPrinter extends DefaultPrettyPrinter {
        private PostmanPrettyPrinter() {
            indentArraysWith(DefaultIndenter.SYSTEM_LINEFEED_INSTANCE);
        }

        private PostmanPrettyPrinter(PostmanPrettyPrinter source) { super(source); }

        @Override
        public DefaultPrettyPrinter createInstance() { return new PostmanPrettyPrinter(this); }

        @Override
        public void writeObjectFieldValueSeparator(JsonGenerator generator) throws IOException {
            generator.writeRaw(": ");
        }

        @Override
        public void writeEndArray(JsonGenerator generator, int values) throws IOException {
            if (!_arrayIndenter.isInline()) --_nesting;
            if (values > 0) _arrayIndenter.writeIndentation(generator, _nesting);
            generator.writeRaw(']');
        }
    }

    private record Actor(String label, String slot, String username, String password) { }
}
