package ar.edu.debates.debate.feature.debates.dto;

import ar.edu.debates.debate.feature.places.dto.PlaceResponse;

import ar.edu.debates.common.api.DebateStatus;
import ar.edu.debates.common.api.DebateFormat;
import ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class DebateResponses {
    private DebateResponses() {
    }

    public record Summary(
            UUID id,
            String title,
            String description,
            Long categoryId,
            String categoryName,
            UUID placeId,
            String placeName,
            String creatorSub,
            String mediatorSub,
            boolean ranked,
            DebateStatus state,
            Instant scheduledStart,
            Instant scheduledEnd,
            String placeSource,
            List<PlaceResponse.Attribution> placeAttributions,
            DebateFormat format,
            String meetingUrl) {
    }

    public record Participant(
            String userSub,
            ParticipantQueueStatus status,
            long queuePosition,
            String posture,
            Instant joinedAt) {
    }

    public record Details(Summary debate, List<Participant> participants) {
    }

}
