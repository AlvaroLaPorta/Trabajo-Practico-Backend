package ar.edu.debates.debate.feature.checkin.service;

import ar.edu.debates.debate.feature.debates.service.DebateStateService;
import ar.edu.debates.debate.feature.places.service.PlaceService;
import ar.edu.debates.debate.shared.exception.DebateConflictException;
import ar.edu.debates.debate.shared.exception.DebateDomainException;
import ar.edu.debates.debate.shared.exception.DebateNotFoundException;

import ar.edu.debates.debate.feature.checkin.domain.CheckIn;
import ar.edu.debates.debate.feature.checkin.domain.CheckInMethod;
import ar.edu.debates.debate.feature.debates.domain.Debate;
import ar.edu.debates.common.api.DebateFormat;
import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus;
import ar.edu.debates.debate.feature.checkin.repository.CheckInRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateParticipantRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
public class DebateCheckInService {
    private static final double MAX_DISTANCE_METERS = 100.0;
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;

    private final DebateRepository debateRepository;
    private final DebateParticipantRepository participantRepository;
    private final CheckInRepository checkInRepository;
    private final PlaceService placeService;

    public DebateCheckInService(DebateRepository debateRepository,
                                DebateParticipantRepository participantRepository,
                                CheckInRepository checkInRepository, PlaceService placeService) {
        this.debateRepository = debateRepository;
        this.participantRepository = participantRepository;
        this.checkInRepository = checkInRepository;
        this.placeService = placeService;
    }

    @Transactional
    public CheckIn recordGps(UUID debateId, String userSub,
                             BigDecimal latitude, BigDecimal longitude) {
        Debate debate = getDebateForCheckIn(debateId);
        if (debate.getFormat() == DebateFormat.VIRTUAL) {
            throw new DebateDomainException("El debate virtual requiere asistencia manual del mediador");
        }
        requireAttendee(debate, userSub);
        if (latitude == null || longitude == null
                || latitude.compareTo(BigDecimal.valueOf(-90)) < 0
                || latitude.compareTo(BigDecimal.valueOf(90)) > 0
                || longitude.compareTo(BigDecimal.valueOf(-180)) < 0
                || longitude.compareTo(BigDecimal.valueOf(180)) > 0) {
            throw new DebateDomainException("Las coordenadas GPS son inválidas");
        }
        var place = placeService.details(debate.getPlace());
        double distance = haversineMeters(
                latitude.doubleValue(), longitude.doubleValue(),
                place.latitude().doubleValue(),
                place.longitude().doubleValue());
        if (distance > MAX_DISTANCE_METERS) {
            throw new DebateDomainException("El usuario se encuentra a más de 100 metros del lugar");
        }
        ensureNotCheckedIn(debateId, userSub);
        return checkInRepository.save(new CheckIn(
                debate, userSub, CheckInMethod.GPS, latitude, longitude, null));
    }

    @Transactional
    public CheckIn recordManual(UUID debateId, String mediatorSub, String attendeeSub) {
        Debate debate = getDebateForCheckIn(debateId);
        if (!mediatorSub.equals(debate.getMediatorSub())) {
            throw new DebateDomainException("Solo el mediador asignado puede registrar asistencia manual");
        }
        requireAttendee(debate, attendeeSub);
        ensureNotCheckedIn(debateId, attendeeSub);
        return checkInRepository.save(new CheckIn(
                debate, attendeeSub, CheckInMethod.MANUAL, null, null, mediatorSub));
    }

    private Debate getDebateForCheckIn(UUID debateId) {
        Debate debate = debateRepository.findByIdForUpdate(debateId)
                .orElseThrow(() -> new DebateNotFoundException("No existe el debate solicitado"));
        if (debate.getState() != DebateStatus.PROGRAMADO) {
            throw new DebateConflictException("El check-in solo está habilitado para debates programados");
        }
        Instant now = Instant.now();
        if (!now.isBefore(debate.getScheduledStart().plus(DebateStateService.CHECK_IN_GRACE))
                || (debate.getScheduledEnd() != null && !now.isBefore(debate.getScheduledEnd()))) {
            throw new DebateConflictException("El plazo para registrar asistencia terminó");
        }
        return debate;
    }

    private void requireAttendee(Debate debate, String userSub) {
        boolean acceptedDebater = participantRepository.findByDebateIdAndUserSub(
                        debate.getId(), userSub)
                .filter(participant -> participant.getQueueStatus() == ParticipantQueueStatus.ACCEPTED)
                .isPresent();
        boolean assignedMediator = userSub != null && userSub.equals(debate.getMediatorSub());
        if (!acceptedDebater && !assignedMediator) {
            throw new DebateDomainException("El usuario no es un asistente confirmado del debate");
        }
    }

    private void ensureNotCheckedIn(UUID debateId, String userSub) {
        if (checkInRepository.existsByDebateIdAndUserSub(debateId, userSub)) {
            throw new DebateConflictException("El usuario ya registró asistencia");
        }
    }

    private static double haversineMeters(double latitude1, double longitude1,
                                          double latitude2, double longitude2) {
        double lat1 = Math.toRadians(latitude1);
        double lat2 = Math.toRadians(latitude2);
        double latDelta = Math.toRadians(latitude2 - latitude1);
        double lonDelta = Math.toRadians(longitude2 - longitude1);
        double a = Math.sin(latDelta / 2) * Math.sin(latDelta / 2)
                + Math.cos(lat1) * Math.cos(lat2)
                * Math.sin(lonDelta / 2) * Math.sin(lonDelta / 2);
        return EARTH_RADIUS_METERS * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
