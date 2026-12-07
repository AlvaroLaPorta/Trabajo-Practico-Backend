package ar.edu.debates.debate.feature.debates.service;

import ar.edu.debates.common.api.DebateFormat;
import ar.edu.debates.common.security.CurrentUser;
import java.time.Instant;
import java.util.UUID;

public record CreateDebateCommand(
        String title,
        String description,
        Long categoryId,
        UUID placeId,
        String creatorSub,
        boolean ranked,
        Instant scheduledStart,
        Instant scheduledEnd,
        DebateFormat format,
        String meetingUrl,
        CurrentUser identity) {
    public CreateDebateCommand(String title, String description, Long categoryId, UUID placeId,
                               String creatorSub, boolean ranked, Instant scheduledStart, Instant scheduledEnd,
                               DebateFormat format, String meetingUrl) {
        this(title, description, categoryId, placeId, creatorSub, ranked, scheduledStart,
                scheduledEnd, format, meetingUrl, null);
    }
    public CreateDebateCommand(String title, String description, Long categoryId, UUID placeId,
                               String creatorSub, boolean ranked, Instant scheduledStart, Instant scheduledEnd) {
        this(title, description, categoryId, placeId, creatorSub, ranked, scheduledStart,
                scheduledEnd, null, null, null);
    }
}
