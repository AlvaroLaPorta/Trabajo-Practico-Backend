package ar.edu.debates.debate.feature.outbox.service;

import ar.edu.debates.debate.feature.outbox.domain.DebateOutboxEvent;
import ar.edu.debates.debate.feature.outbox.repository.DebateOutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class VotingWithdrawalOutbox {
    public static final String WITHDRAW = "VOTING_WITHDRAW_DEBATER";
    public static final String CANCEL = "VOTING_CANCEL_ACTIVE_DEBATE";

    private final DebateOutboxEventRepository events;
    private final ObjectMapper mapper;

    public VotingWithdrawalOutbox(DebateOutboxEventRepository events, ObjectMapper mapper) {
        this.events = events;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void withdraw(UUID debateId, String userSub, Instant at) {
        events.save(new DebateOutboxEvent(debateId, WITHDRAW,
                mapper.valueToTree(Map.of("userSub", userSub)).toString(), at));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void cancel(UUID debateId, Instant at) {
        events.save(new DebateOutboxEvent(debateId, CANCEL, "{}", at));
    }
}
