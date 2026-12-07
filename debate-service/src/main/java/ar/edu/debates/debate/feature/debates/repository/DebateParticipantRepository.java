package ar.edu.debates.debate.feature.debates.repository;

import ar.edu.debates.debate.feature.debates.domain.DebateParticipant;
import ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface DebateParticipantRepository extends JpaRepository<DebateParticipant, Long> {
    boolean existsByDebateIdAndUserSub(UUID debateId, String userSub);

    @Query(value = """
            select exists (
                select 1 from db_debate.debate_participant p
                join db_debate.debate d on d.id = p.debate_id
                where p.user_sub = :userSub and p.queue_status = 'ACCEPTED'
                  and d.state not in ('FINALIZADO', 'CANCELADO')
                  and d.scheduled_start < :scheduledEnd
                  and coalesce(d.scheduled_end, d.scheduled_start) > :scheduledStart
            )
            """, nativeQuery = true)
    boolean existsUserCommitmentOverlap(@Param("userSub") String userSub,
                                        @Param("scheduledStart") java.time.Instant scheduledStart,
                                        @Param("scheduledEnd") java.time.Instant scheduledEnd);

    @Query(value = """
            select exists (
                select 1 from db_debate.debate_participant p
                join db_debate.debate d on d.id = p.debate_id
                where d.id <> :debateId
                  and p.user_sub = :userSub and p.queue_status = 'ACCEPTED'
                  and d.state not in ('FINALIZADO', 'CANCELADO')
                  and d.scheduled_start < :extendedEnd
                  and coalesce(d.scheduled_end, d.scheduled_start) > :previousEnd
            )
            """, nativeQuery = true)
    boolean existsUserCommitmentOverlapDuringExtension(@Param("debateId") UUID debateId,
            @Param("userSub") String userSub, @Param("previousEnd") java.time.Instant previousEnd,
            @Param("extendedEnd") java.time.Instant extendedEnd);

    long countByDebateIdAndQueueStatus(UUID debateId, ParticipantQueueStatus queueStatus);

    List<DebateParticipant> findByDebateIdAndQueueStatusOrderByQueuePositionAsc(
            UUID debateId, ParticipantQueueStatus queueStatus, Pageable pageable);

    Optional<DebateParticipant> findTopByDebateIdOrderByQueuePositionDesc(UUID debateId);

    Optional<DebateParticipant> findTopByDebateIdAndQueueStatusNotOrderByQueuePositionAsc(
            UUID debateId, ParticipantQueueStatus excludedStatus);

    Optional<DebateParticipant> findByDebateIdAndUserSub(UUID debateId, String userSub);
    List<DebateParticipant> findByDebateIdOrderByQueuePositionAsc(UUID debateId);
    List<DebateParticipant> findByDebateIdAndResultEligibleTrueOrderByQueuePositionAsc(UUID debateId);
    List<DebateParticipant> findAllByUserSubAndQueueStatusIn(
            String userSub, Collection<ParticipantQueueStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from DebateParticipant p where p.id = :id")
    Optional<DebateParticipant> findByIdForUpdate(@Param("id") Long id);
}
