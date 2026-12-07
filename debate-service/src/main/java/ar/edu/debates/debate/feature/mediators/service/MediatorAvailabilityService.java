package ar.edu.debates.debate.feature.mediators.service;

import ar.edu.debates.debate.feature.mediators.domain.CuratedMediator;
import ar.edu.debates.debate.feature.mediators.domain.MediatorAvailability;
import ar.edu.debates.debate.feature.mediators.dto.AvailabilityRequest;
import ar.edu.debates.debate.feature.mediators.repository.CuratedMediatorRepository;
import ar.edu.debates.debate.feature.mediators.repository.MediatorAvailabilityRepository;
import ar.edu.debates.debate.shared.exception.DebateDomainException;
import ar.edu.debates.debate.shared.exception.DebateForbiddenException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

@Service
public class MediatorAvailabilityService {
    private final MediatorAvailabilityRepository availabilityRepository;
    private final CuratedMediatorRepository curatedMediatorRepository;

    public MediatorAvailabilityService(MediatorAvailabilityRepository availabilityRepository,
                                       CuratedMediatorRepository curatedMediatorRepository) {
        this.availabilityRepository = availabilityRepository;
        this.curatedMediatorRepository = curatedMediatorRepository;
    }

    @Transactional(readOnly = true)
    public List<String> getCuratedMediators() {
        return curatedMediatorRepository.findAll().stream()
                .map(CuratedMediator::getUserSub)
                .sorted()
                .toList();
    }

    @Transactional
    public void addMediator(String userSub) {
        if (userSub == null || userSub.isBlank()) {
            throw new DebateDomainException("El identificador del mediador es obligatorio");
        }
        if (!curatedMediatorRepository.existsById(userSub)) {
            curatedMediatorRepository.save(new CuratedMediator(userSub));
        }
    }

    @Transactional
    public void removeMediator(String userSub) {
        availabilityRepository.findAllByMediatorSubAndActiveTrueOrderByAvailableFromAsc(userSub)
                .forEach(MediatorAvailability::deactivate);
        curatedMediatorRepository.deleteById(userSub);
    }

    @Transactional(readOnly = true)
    public void requireCurated(String userSub) {
        if (userSub == null || !curatedMediatorRepository.existsById(userSub)) {
            throw new DebateForbiddenException("El usuario no está habilitado como mediador curado");
        }
    }

    @Transactional
    public List<MediatorAvailability> replaceAvailability(
            String mediatorSub, AvailabilityRequest request) {
        Instant now = Instant.now();
        List<AvailabilityRequest.Interval> intervals = request.intervals().stream()
                .sorted(Comparator.comparing(AvailabilityRequest.Interval::availableFrom))
                .toList();
        for (int index = 0; index < intervals.size(); index++) {
            AvailabilityRequest.Interval interval = intervals.get(index);
            if (!interval.availableUntil().isAfter(interval.availableFrom())
                    || !interval.availableUntil().isAfter(now)) {
                throw new DebateDomainException("Cada franja debe finalizar en el futuro");
            }
            if (index > 0 && intervals.get(index - 1).availableUntil()
                    .isAfter(interval.availableFrom())) {
                throw new DebateDomainException("Las franjas horarias no pueden superponerse");
            }
        }

        availabilityRepository.findAllByMediatorSubAndActiveTrueOrderByAvailableFromAsc(mediatorSub)
                .forEach(MediatorAvailability::deactivate);
        List<MediatorAvailability> replacements = intervals.stream()
                .map(interval -> new MediatorAvailability(
                        mediatorSub, interval.availableFrom(), interval.availableUntil()))
                .toList();
        return availabilityRepository.saveAll(replacements);
    }

    @Transactional(readOnly = true)
    public List<String> getAvailableMediators() {
        Instant now = Instant.now();
        return availabilityRepository
                .findAllByActiveTrueAndAvailableUntilAfterOrderByMediatorSubAscAvailableFromAsc(now)
                .stream().map(MediatorAvailability::getMediatorSub).distinct().toList();
    }
}