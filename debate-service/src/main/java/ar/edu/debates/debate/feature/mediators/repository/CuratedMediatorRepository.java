package ar.edu.debates.debate.feature.mediators.repository;

import ar.edu.debates.debate.feature.mediators.domain.CuratedMediator;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CuratedMediatorRepository extends JpaRepository<CuratedMediator, String> { }
