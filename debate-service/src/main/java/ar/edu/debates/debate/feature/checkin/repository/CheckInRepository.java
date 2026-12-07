package ar.edu.debates.debate.feature.checkin.repository;

import ar.edu.debates.debate.feature.checkin.domain.CheckIn;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface CheckInRepository extends JpaRepository<CheckIn, UUID> {
    boolean existsByDebateIdAndUserSub(UUID debateId, String userSub);
}
