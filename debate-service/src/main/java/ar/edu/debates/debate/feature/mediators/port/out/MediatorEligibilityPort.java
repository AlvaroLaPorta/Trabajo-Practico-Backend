package ar.edu.debates.debate.feature.mediators.port.out;

import ar.edu.debates.common.security.CurrentUser;
import java.util.List;

public interface MediatorEligibilityPort {
    void assertDebaterEligible(String userSub, Long categoryId, boolean ranked);
    default void assertDebaterEligible(CurrentUser currentUser, Long categoryId, boolean ranked) {
        assertDebaterEligible(currentUser.sub(), categoryId, ranked);
    }
    int getDqPoints(String userSub, Long categoryId);
    List<String> eligibleMediatorSubs(Long categoryId, List<String> candidateSubs, boolean ranked);
    default List<String> eligibleMediatorSubs(
            Long categoryId, List<String> candidateSubs, boolean ranked, int minimumMqPoints) {
        return eligibleMediatorSubs(categoryId, candidateSubs, ranked);
    }
}
