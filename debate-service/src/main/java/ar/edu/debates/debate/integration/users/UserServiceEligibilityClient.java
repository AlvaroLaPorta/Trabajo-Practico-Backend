package ar.edu.debates.debate.integration.users;

import ar.edu.debates.debate.shared.exception.DebateDependencyException;
import ar.edu.debates.debate.feature.mediators.port.out.MediatorEligibilityPort;
import ar.edu.debates.debate.shared.exception.DebateForbiddenException;
import ar.edu.debates.common.security.CurrentUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.function.Supplier;

@Component
public class UserServiceEligibilityClient implements MediatorEligibilityPort {
    private final RestClient restClient;
    private final int minimumCasualDebates;

    public UserServiceEligibilityClient(
            @Qualifier("userServiceRestClient") RestClient userServiceRestClient,
            @Value("${debate.eligibility.minimum-casual-debates}") int minimumCasualDebates) {
        this.restClient = userServiceRestClient;
        this.minimumCasualDebates = minimumCasualDebates;
    }

    @Override
    public void assertDebaterEligible(String userSub, Long categoryId, boolean ranked) {
        UserEligibility eligibility = getEligibility(userSub, categoryId);
        assertEligibility(eligibility, ranked);
    }

    @Override
    public void assertDebaterEligible(CurrentUser currentUser, Long categoryId, boolean ranked) {
        UserEligibility eligibility = execute(() -> restClient.post()
                .uri("/internal/users/eligibility")
                .body(new EligibilityProvisionRequest(currentUser.sub(), currentUser.username(),
                        currentUser.email(), currentUser.emailVerified(), categoryId))
                .retrieve().body(UserEligibility.class));
        if (eligibility == null) {
            throw new DebateDependencyException("User Service devolvió una respuesta vacía", null);
        }
        assertEligibility(eligibility, ranked);
    }

    private void assertEligibility(UserEligibility eligibility, boolean ranked) {
        if (!"ACTIVE".equals(eligibility.accountStatus())) {
            throw new DebateForbiddenException("La cuenta no está habilitada para debatir");
        }
        if (ranked && eligibility.casualDebatesCount() < minimumCasualDebates) {
            throw new DebateForbiddenException(
                    "Se requieren " + minimumCasualDebates + " debates casuales antes de competir");
        }
    }

    @Override
    public int getDqPoints(String userSub, Long categoryId) {
        return getEligibility(userSub, categoryId).dqPoints();
    }

    @Override
    public List<String> eligibleMediatorSubs(Long categoryId, List<String> candidateSubs, boolean ranked) {
        return eligibleMediatorSubs(categoryId, candidateSubs, ranked, 0);
    }

    @Override
    public List<String> eligibleMediatorSubs(
            Long categoryId, List<String> candidateSubs, boolean ranked, int minimumMqPoints) {
        if (candidateSubs.isEmpty()) return List.of();
        MediatorEligibilityResult result = execute(() -> restClient.post()
                .uri("/internal/users/mediator-eligibility")
                .body(new MediatorEligibilityRequest(categoryId,
                        ranked ? minimumMqPoints : 0, candidateSubs))
                .retrieve()
                .body(MediatorEligibilityResult.class));
        return result == null || result.eligibleMediatorSubs() == null
                ? List.of() : result.eligibleMediatorSubs();
    }

    private UserEligibility getEligibility(String userSub, Long categoryId) {
        UserEligibility eligibility = execute(() -> restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/internal/users/{sub}/eligibility")
                        .queryParam("categoryId", categoryId)
                        .build(userSub))
                .retrieve()
                .body(UserEligibility.class));
        if (eligibility == null) {
            throw new DebateDependencyException("User Service devolvió una respuesta vacía", null);
        }
        return eligibility;
    }

    private static <T> T execute(Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode() == HttpStatus.NOT_FOUND) {
                throw new DebateForbiddenException("El usuario no existe en User Service");
            }
            throw new DebateDependencyException(
                    "User Service rechazó o no pudo procesar la consulta de elegibilidad", exception);
        } catch (ResourceAccessException exception) {
            throw new DebateDependencyException("User Service no está disponible", exception);
        }
    }

    private record UserEligibility(
            String sub, Long categoryId, String accountStatus, int dqPoints,
            int mqPoints, int casualDebatesCount) {
    }

    private record MediatorEligibilityRequest(
            Long categoryId, int minimumMqPoints, List<String> candidateSubs) {
    }

    private record MediatorEligibilityResult(List<String> eligibleMediatorSubs) {
    }

    private record EligibilityProvisionRequest(
            String sub, String username, String email, boolean emailVerified, Long categoryId) { }
}
