package ar.edu.debates.debate.integration.users;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClient;

import java.util.UUID;

@Component
public class UserResultClient {
    private final RestClient restClient;

    public UserResultClient(@Qualifier("userServiceRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    public void applyResult(UUID debateId, JsonNode payload) {
        ApplyResultResponse response = restClient.post()
                .uri("/internal/results/{debateId}", debateId)
                .body(payload)
                .retrieve()
                .body(ApplyResultResponse.class);
        if (response == null) {
            throw new RestClientException("User Service devolvió una respuesta vacía");
        }
    }

    public void applyOffense(JsonNode payload) {
        restClient.post().uri("/internal/offenses").body(payload).retrieve().toBodilessEntity();
    }

    private record ApplyResultResponse(boolean applied) {
    }
}
