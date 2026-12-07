package ar.edu.debates.debate.feature.debates.service;

import ar.edu.debates.common.api.CreatorRole;
import ar.edu.debates.common.api.DebateFormat;
import ar.edu.debates.debate.feature.categories.domain.Category;
import ar.edu.debates.debate.feature.debates.domain.Debate;
import ar.edu.debates.debate.feature.debates.domain.DebateParticipant;
import ar.edu.debates.debate.feature.debates.domain.ParticipantQueueStatus;
import ar.edu.debates.debate.feature.debates.repository.DebateParticipantRepository;
import ar.edu.debates.debate.feature.debates.repository.DebateRepository;
import ar.edu.debates.debate.feature.places.service.PlaceService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DebateReadServiceTest {

    private final DebateRepository debateRepository = mock(DebateRepository.class);
    private final DebateParticipantRepository participantRepository = mock(DebateParticipantRepository.class);
    private final PlaceService placeService = mock(PlaceService.class);
    private final DebateReadService service = new DebateReadService(debateRepository, participantRepository, placeService);

    @Test
    @SuppressWarnings("unchecked")
    void findDebatesMasksMeetingUrlInPublicListings() {
        Debate debate = virtualDebate("creator-sub", "mediator-sub");
        when(debateRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(debate)));

        var page = service.findDebates(null, null, null, null, PageRequest.of(0, 10));

        assertEquals(1, page.getTotalElements());
        assertNull(page.getContent().get(0).meetingUrl());
    }

    @Test
    void getDetailsMasksMeetingUrlForAnonymousAndExternalUsers() {
        UUID id = UUID.randomUUID();
        Debate debate = virtualDebate("creator-sub", "mediator-sub");
        when(debateRepository.findById(id)).thenReturn(Optional.of(debate));
        when(participantRepository.findByDebateIdOrderByQueuePositionAsc(id)).thenReturn(List.of());

        assertNull(service.getDetails(id).debate().meetingUrl());
        assertNull(service.getDetails(id, "outsider-sub", false).debate().meetingUrl());
    }

    @Test
    void getDetailsExposesMeetingUrlToCreatorMediatorParticipantsAndAdmins() {
        UUID id = UUID.randomUUID();
        Debate debate = virtualDebate("creator-sub", "mediator-sub");
        DebateParticipant participant = mock(DebateParticipant.class);
        when(participant.getUserSub()).thenReturn("debater-sub");
        when(participant.getQueueStatus()).thenReturn(ParticipantQueueStatus.ACCEPTED);
        when(participant.getQueuePosition()).thenReturn(1L);
        when(participant.getJoinedAt()).thenReturn(Instant.now());

        when(debateRepository.findById(id)).thenReturn(Optional.of(debate));
        when(participantRepository.findByDebateIdOrderByQueuePositionAsc(id)).thenReturn(List.of(participant));

        assertEquals("https://meet.example.local/sala-1", service.getDetails(id, "creator-sub", false).debate().meetingUrl());
        assertEquals("https://meet.example.local/sala-1", service.getDetails(id, "mediator-sub", false).debate().meetingUrl());
        assertEquals("https://meet.example.local/sala-1", service.getDetails(id, "debater-sub", false).debate().meetingUrl());
        assertEquals("https://meet.example.local/sala-1", service.getDetails(id, "admin-sub", true).debate().meetingUrl());
    }

    private static Debate virtualDebate(String creatorSub, String mediatorSub) {
        Category category = mock(Category.class);
        when(category.getId()).thenReturn(1L);
        when(category.getName()).thenReturn("Tecnología");

        Debate debate = new Debate(
                "Debate virtual", "Descripción", category, null,
                creatorSub, CreatorRole.DEBATTER, false,
                Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200),
                DebateFormat.VIRTUAL, "https://meet.example.local/sala-1");
        debate.claimMediator(mediatorSub, Instant.now());
        return debate;
    }
}