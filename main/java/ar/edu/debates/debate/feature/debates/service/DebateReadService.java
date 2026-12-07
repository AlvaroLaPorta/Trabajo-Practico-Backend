package ar.edu.debates.debate.feature.debates.service;

import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.debate.feature.debates.domain.Debate;
import ar.edu.debates.debate.feature.debates.dto.DebateResponses;
import ar.edu.debates.debate.feature.debates.repository.DebateParticipantRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateRepository;
import ar.edu.debates.debate.feature.places.service.PlaceService;
import ar.edu.debates.debate.shared.exception.DebateDomainException;
import ar.edu.debates.debate.shared.exception.DebateNotFoundException;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class DebateReadService {
    private final DebateRepository debateRepository;
    private final DebateParticipantRepository participantRepository;
    private final PlaceService placeService;

    public DebateReadService(DebateRepository debateRepository,
                             DebateParticipantRepository participantRepository,
                             PlaceService placeService) {
        this.debateRepository = debateRepository;
        this.participantRepository = participantRepository;
        this.placeService = placeService;
    }

    @Transactional(readOnly = true)
    public Page<DebateResponses.Summary> findDebates(Long categoryId, DebateStatus state,
                                                     Instant startsAfter, Instant startsBefore,
                                                     Pageable pageable) {
        if (pageable.getPageSize() > 100) {
            throw new DebateDomainException("El tamaño máximo de página es 100");
        }
        if (startsAfter != null && startsBefore != null && startsBefore.isBefore(startsAfter)) {
            throw new DebateDomainException("El fin del rango no puede preceder al inicio");
        }
        Specification<Debate> filters = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (categoryId != null) {
                predicates.add(cb.equal(root.get("category").get("id"), categoryId));
            }
            if (state != null) {
                predicates.add(cb.equal(root.get("state"), state));
            }
            if (startsAfter != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.<Instant>get("scheduledStart"), startsAfter));
            }
            if (startsBefore != null) {
                predicates.add(cb.lessThanOrEqualTo(root.<Instant>get("scheduledStart"), startsBefore));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by("scheduledStart").ascending());
        return debateRepository.findAll(filters, ordered)
                .map(debate -> toSummary(debate, false));
    }

    @Transactional(readOnly = true)
    public DebateResponses.Details getDetails(UUID id) {
        return getDetails(id, null, false);
    }

    @Transactional(readOnly = true)
    public DebateResponses.Details getDetails(UUID id, String viewerSub, boolean isAdmin) {
        Debate debate = debateRepository.findById(id)
                .orElseThrow(() -> new DebateNotFoundException("No existe el debate solicitado"));
        var participants = participantRepository.findByDebateIdOrderByQueuePositionAsc(id).stream()
                .map(participant -> new DebateResponses.Participant(
                        participant.getUserSub(), participant.getQueueStatus(),
                        participant.getQueuePosition(), participant.getPosture(), participant.getJoinedAt()))
                .toList();

        boolean canViewMeetingUrl = isAdmin
                || (viewerSub != null && (viewerSub.equals(debate.getCreatorSub())
                        || viewerSub.equals(debate.getMediatorSub())
                        || participants.stream().anyMatch(p -> viewerSub.equals(p.userSub()))));

        return new DebateResponses.Details(toSummary(debate, canViewMeetingUrl), participants);
    }

    public DebateResponses.Summary toSummary(Debate debate) {
        return toSummary(debate, true);
    }

    public DebateResponses.Summary toSummary(Debate debate, boolean includeMeetingUrl) {
        var place = debate.getPlace() == null ? null : placeService.details(debate.getPlace());
        return new DebateResponses.Summary(
                debate.getId(), debate.getTitle(), debate.getDescription(),
                debate.getCategory().getId(), debate.getCategory().getName(),
                debate.getPlace() == null ? null : debate.getPlace().getId(), place == null ? null : place.name(),
                debate.getCreatorSub(), debate.getMediatorSub(), debate.isRanked(),
                debate.getState(), debate.getScheduledStart(), debate.getScheduledEnd(),
                place == null ? null : place.source(), place == null ? List.of() : place.attributions(),
                debate.getFormat(), includeMeetingUrl ? debate.getMeetingUrl() : null);
    }
}