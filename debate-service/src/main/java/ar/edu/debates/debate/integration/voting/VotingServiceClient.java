package ar.edu.debates.debate.integration.voting;

import ar.edu.debates.common.api.DebateSnapshotRequest;
import ar.edu.debates.common.api.VotingTally;
import ar.edu.debates.debate.shared.exception.DebateDependencyException;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class VotingServiceClient {
    private final RestClient restClient;

    public VotingServiceClient(@Qualifier("votingServiceRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    public OpenedVotingSession openSession(UUID debateId, String mediatorSub, int durationMinutes) {
        try {
            OpenedVotingSession response = restClient.post()
                    .uri("/internal/debates/{id}/sessions", debateId)
                    .body(new OpenSessionRequest(mediatorSub, durationMinutes))
                    .retrieve()
                    .body(OpenedVotingSession.class);
            if (response == null) {
                throw new DebateDependencyException(
                        "Voting Service devolvió una respuesta vacía al abrir la sesión", null);
            }
            return response;
        } catch (RestClientResponseException exception) {
            throw new DebateDependencyException(
                    "Voting Service rechazó o no pudo abrir la sesión", exception);
        } catch (ResourceAccessException exception) {
            throw new DebateDependencyException("Voting Service no está disponible", exception);
        }
    }

    public void synchronizeSnapshot(UUID debateId, DebateSnapshotRequest request) {
        try {
            restClient.put()
                    .uri("/internal/debates/{id}/snapshot", debateId)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException exception) {
            throw new DebateDependencyException(
                    "Voting Service rechazó o no pudo sincronizar el snapshot", exception);
        } catch (ResourceAccessException exception) {
            throw new DebateDependencyException("Voting Service no está disponible", exception);
        }
    }

    public void cancelSnapshot(UUID debateId) {
        try {
            restClient.post()
                    .uri("/internal/debates/{id}/cancel", debateId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException exception) {
            throw new DebateDependencyException(
                    "Voting Service rechazó o no pudo cancelar el snapshot", exception);
        } catch (ResourceAccessException exception) {
            throw new DebateDependencyException("Voting Service no está disponible", exception);
        }
    }

    public void closeRegularSessions(UUID debateId) {
        try {
            restClient.post().uri("/internal/debates/{id}/close-regular-sessions", debateId)
                    .retrieve().toBodilessEntity();
        } catch (RestClientResponseException | ResourceAccessException exception) {
            throw new DebateDependencyException(
                    "Voting Service no pudo cerrar las sesiones normales del debate", exception);
        }
    }

    public void cancelActiveDebate(UUID debateId) {
        try {
            restClient.post().uri("/internal/debates/{id}/cancel-active", debateId).retrieve().toBodilessEntity();
        } catch (RestClientResponseException | ResourceAccessException exception) {
            throw new DebateDependencyException("Voting Service no pudo cancelar el debate activo", exception);
        }
    }

    public void withdrawDebater(UUID debateId, String userSub) {
        try {
            restClient.post().uri("/internal/debates/{id}/withdraw/{sub}", debateId, userSub)
                    .retrieve().toBodilessEntity();
        } catch (RestClientResponseException | ResourceAccessException exception) {
            throw new DebateDependencyException("Voting Service no pudo registrar el retiro", exception);
        }
    }

    private record OpenSessionRequest(String mediatorSub, int durationMinutes) {
    }

    public record OpenedVotingSession(
            UUID id, UUID debateId, int sessionNumber, boolean suddenDeath, String state,
            java.time.Instant openedAt, java.time.Instant expiresAt,
            java.time.Instant closedAt) {
    }

    public VotingTally getTally(UUID debateId) {
        try {
            VotingTally response = restClient.post()
                    .uri("/internal/debates/{id}/tally", debateId)
                    .retrieve()
                    .body(VotingTally.class);
            if (response == null) {
                throw new DebateDependencyException(
                        "Voting Service devolvió una respuesta vacía al consolidar", null);
            }
            return response;
        } catch (RestClientResponseException exception) {
            throw new DebateDependencyException(
                    "Voting Service rechazó o no pudo consolidar el recuento", exception);
        } catch (ResourceAccessException exception) {
            throw new DebateDependencyException("Voting Service no está disponible", exception);
        }
    }

    public MediatorRatingSummary getMediatorRating(UUID debateId) {
        try {
            MediatorRatingSummary response = restClient.get()
                    .uri("/internal/debates/{id}/mediator-rating", debateId)
                    .retrieve().body(MediatorRatingSummary.class);
            if (response == null) {
                throw new DebateDependencyException("Voting Service devolvió una calificación vacía", null);
            }
            return response;
        } catch (RestClientResponseException | ResourceAccessException exception) {
            throw new DebateDependencyException("No se pudo consultar la calificación del mediador", exception);
        }
    }

    public record MediatorRatingSummary(
            UUID debateId, String mediatorSub, long ratingCount, BigDecimal averageRating,
            long ratingSum, long mqPointsSum) {
    }

}
