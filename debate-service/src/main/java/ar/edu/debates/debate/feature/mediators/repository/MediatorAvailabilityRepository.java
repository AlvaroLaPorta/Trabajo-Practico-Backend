package ar.edu.debates.debate.feature.mediators.repository;

import ar.edu.debates.debate.feature.mediators.domain.MediatorAvailability;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MediatorAvailabilityRepository extends JpaRepository<MediatorAvailability, UUID> {
    List<MediatorAvailability> findAllByActiveTrueOrderByMediatorSubAscAvailableFromAsc();
    List<MediatorAvailability> findAllByActiveTrueAndAvailableUntilAfterOrderByMediatorSubAscAvailableFromAsc(
            java.time.Instant now);
    List<MediatorAvailability> findAllByMediatorSubAndActiveTrueOrderByAvailableFromAsc(String mediatorSub);
    List<MediatorAvailability> findAllByActiveTrueAndAvailableFromLessThanEqualAndAvailableUntilGreaterThanEqualOrderByMediatorSubAsc(
            java.time.Instant scheduledStart, java.time.Instant scheduledEnd);
}
