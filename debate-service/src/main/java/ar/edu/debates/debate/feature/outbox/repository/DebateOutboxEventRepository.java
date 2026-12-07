package ar.edu.debates.debate.feature.outbox.repository;

import ar.edu.debates.debate.feature.outbox.domain.DebateOutboxEvent;
import ar.edu.debates.debate.feature.outbox.domain.OutboxStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DebateOutboxEventRepository extends JpaRepository<DebateOutboxEvent, UUID> {
    boolean existsByAggregateIdAndEventType(UUID aggregateId, String eventType);
    boolean existsByAggregateIdAndEventTypeAndStatusNot(UUID aggregateId, String eventType, OutboxStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from DebateOutboxEvent e where e.id = :id")
    Optional<DebateOutboxEvent> findByIdForUpdate(@Param("id") UUID id);

    List<DebateOutboxEvent> findByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAscCreatedAtAscIdAsc(
            OutboxStatus status, Instant now, Pageable pageable);

    @Query(value = """
            select exists(select 1 from db_debate.outbox_event current_event
                join db_debate.outbox_event e on e.id <> current_event.id
                where current_event.id = :eventId
                  and e.event_type = 'OFFENSE' and e.status <> 'DELIVERED'
                  and e.payload->>'userSub' = current_event.payload->>'userSub'
                  and e.payload->>'ranked' = current_event.payload->>'ranked'
                  and (cast(e.payload->>'occurredAt' as timestamptz), e.aggregate_id, e.payload->>'role')
                      < (cast(current_event.payload->>'occurredAt' as timestamptz), current_event.aggregate_id,
                         current_event.payload->>'role'))
            """, nativeQuery = true)
    boolean existsEarlierUndeliveredOffense(@Param("eventId") UUID eventId);

    @Query(value = """
            select exists(select 1 from db_debate.outbox_event e
                where e.event_type = 'OFFENSE' and e.status <> 'DELIVERED'
                  and e.payload->>'ranked' = 'true' and e.payload->>'userSub' in (:subs)
                  and (e.aggregate_id = :debateId or cast(e.payload->>'occurredAt' as timestamptz) <= :createdAt))
            or exists(select 1 from db_debate.outbox_event e
                where e.event_type = 'DEBATE_RESULT' and e.status <> 'DELIVERED'
                  and e.payload->>'casual' = 'false' and (e.created_at, e.id) < (:createdAt, :eventId)
                  and (e.payload->>'mediatorSub' in (:subs) or exists (
                      select 1 from jsonb_array_elements(e.payload->'participants') p
                      where p->>'userSub' in (:subs))))
            """, nativeQuery = true)
    boolean existsEarlierReputationEvent(@Param("eventId") UUID eventId, @Param("debateId") UUID debateId,
                                         @Param("createdAt") Instant createdAt, @Param("subs") List<String> subs);
}
