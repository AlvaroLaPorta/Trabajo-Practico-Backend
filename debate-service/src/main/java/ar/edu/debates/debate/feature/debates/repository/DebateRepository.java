package ar.edu.debates.debate.feature.debates.repository;

import ar.edu.debates.debate.feature.debates.domain.Debate;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import ar.edu.debates.common.api.DebateStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DebateRepository extends JpaRepository<Debate, UUID>, JpaSpecificationExecutor<Debate> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Debate d where d.id = :id")
    Optional<Debate> findByIdForUpdate(@Param("id") UUID id);

    List<Debate> findAllByMediatorSubAndStateIn(
            String mediatorSub, Collection<DebateStatus> states);

    List<Debate> findAllByStateInAndScheduledStartLessThanEqualOrderByScheduledStartAsc(
            Collection<DebateStatus> states, Instant scheduledStart);

    List<Debate> findAllByStateInAndCreatedAtLessThanEqual(
            Collection<DebateStatus> states, Instant createdAt);

    List<Debate> findAllByState(DebateStatus state);

    List<Debate> findAllByStateAndScheduledStartAfter(DebateStatus state, Instant scheduledStart);

    @Query(value = """
            select exists (
                select 1 from db_debate.debate d
                where d.mediator_sub = :mediatorSub
                  and d.state not in ('FINALIZADO', 'CANCELADO')
                  and d.scheduled_start < :scheduledEnd
                  and coalesce(d.scheduled_end, d.scheduled_start) > :scheduledStart
            )
            """, nativeQuery = true)
    boolean existsMediatorCommitmentOverlap(@Param("mediatorSub") String mediatorSub,
                                            @Param("scheduledStart") Instant scheduledStart,
                                            @Param("scheduledEnd") Instant scheduledEnd);

    @Query(value = """
            select exists (
                select 1 from db_debate.debate d
                where d.id <> :debateId
                  and d.mediator_sub = :mediatorSub
                  and d.state not in ('FINALIZADO', 'CANCELADO')
                  and d.scheduled_start < :extendedEnd
                  and coalesce(d.scheduled_end, d.scheduled_start) > :previousEnd
            )
            """, nativeQuery = true)
    boolean existsMediatorCommitmentOverlapDuringExtension(@Param("debateId") UUID debateId,
            @Param("mediatorSub") String mediatorSub, @Param("previousEnd") Instant previousEnd,
            @Param("extendedEnd") Instant extendedEnd);

    List<Debate> findAllByStateAndScheduledEndLessThanEqual(DebateStatus state, Instant scheduledEnd);
}
