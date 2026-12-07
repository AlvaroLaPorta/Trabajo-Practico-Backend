package ar.edu.debates.user.feature.scoring.dto;

import ar.edu.debates.common.api.DebateResult;
import ar.edu.debates.user.feature.scoring.service.DebateResultCommand;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DebateResultContractTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void acceptsExistingOutboxPayloadAndMapsItToTheUserCommand() throws Exception {
        String existingPayload = """
                {"categoryId":12,"casual":false,"draw":false,
                 "participants":[{"userSub":"a","placement":1},{"userSub":"b","placement":2}],
                 "mediatorSub":"mediator","mediatorMqDelta":35}
                """;
        DebateResult result = json.readValue(existingPayload, DebateResult.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertTrue(factory.getValidator().validate(result).isEmpty());
        }
        UUID debateId = UUID.randomUUID();
        DebateResultCommand command = DebateResultCommand.from(debateId, result);
        assertEquals(debateId, command.debateId());
        assertEquals(12L, command.categoryId());
        assertFalse(command.casual());
        assertFalse(command.draw());
        assertEquals(List.of(new DebateResultCommand.ParticipantResult("a", 1),
                new DebateResultCommand.ParticipantResult("b", 2)), command.participants());
        assertEquals("mediator", command.mediatorSub());
        assertEquals(35, command.mediatorMqDelta());
        assertEquals(json.readTree(existingPayload), json.readTree(json.writeValueAsString(result)));
    }

    @Test
    void rejectsInvalidResultsAtTheSharedContractBoundary() {
        var invalid = new DebateResult(null, true, false,
                List.of(new DebateResult.Participant("", 0), new DebateResult.Participant("b", null)), null, null);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var properties = factory.getValidator().validate(invalid).stream()
                    .map(violation -> violation.getPropertyPath().toString()).toList();
            assertTrue(properties.contains("categoryId"));
            assertTrue(properties.contains("participants[0].userSub"));
            assertTrue(properties.contains("participants[0].placement"));
            assertTrue(properties.contains("participants[1].placement"));
            assertFalse(factory.getValidator().validate(new DebateResult(1L, true, false,
                    List.of(new DebateResult.Participant("a", 1)), null, null)).isEmpty());
        }
    }
}
