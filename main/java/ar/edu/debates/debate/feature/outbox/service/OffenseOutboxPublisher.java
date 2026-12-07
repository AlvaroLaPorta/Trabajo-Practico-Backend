package ar.edu.debates.debate.feature.outbox.service;

import ar.edu.debates.debate.feature.debates.domain.Debate;
import ar.edu.debates.debate.feature.debates.domain.DebateParticipant;
import ar.edu.debates.debate.feature.outbox.domain.DebateOutboxEvent;
import ar.edu.debates.debate.feature.outbox.repository.DebateOutboxEventRepository;
import ar.edu.debates.common.api.DebateOffense;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class OffenseOutboxPublisher {
    public static final String EVENT_TYPE = "OFFENSE";
    private final DebateOutboxEventRepository events;
    private final ObjectMapper objectMapper;
    public OffenseOutboxPublisher(DebateOutboxEventRepository events, ObjectMapper objectMapper) {
        this.events = events;
        this.objectMapper = objectMapper;
    }

    public void publish(Debate debate, String userSub, String role, String kind,
                        Instant occurredAt, List<DebateParticipant> accepted) {
        var payload = new DebateOffense(debate.getId(), userSub, debate.getCategory().getId(), role, kind,
                debate.isRanked(), occurredAt.truncatedTo(ChronoUnit.MICROS), accepted.stream().map(DebateParticipant::getUserSub).toList());
        try {
            events.save(new DebateOutboxEvent(debate.getId(), EVENT_TYPE,
                    objectMapper.writeValueAsString(payload), Instant.now()));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("No se pudo registrar la ofensa", exception);
        }
    }
}
