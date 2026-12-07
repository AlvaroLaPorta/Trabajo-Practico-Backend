package ar.edu.debates.user.feature.scoring.domain;

import ar.edu.debates.user.feature.profile.domain.UserProfile;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PendingScorePenaltyTest {
    @Test
    void unpaidDqPenaltyIsDeductedBeforeFutureGains() {
        var score = new UserCategoryScore(new UserProfile("sub", "user", "user@example.org"), 1L);
        score.setDqPoints(10);
        score.applyDqPenalty(25);
        assertEquals(0, score.getDqPoints());
        assertEquals(15, score.getPendingDqPenalty());
        score.addDqPoints(8);
        assertEquals(0, score.getDqPoints());
        assertEquals(7, score.getPendingDqPenalty());
        score.addDqPoints(10);
        assertEquals(3, score.getDqPoints());
        assertEquals(0, score.getPendingDqPenalty());
    }

    @Test
    void mqDebtIsSeparateAndNegativePenaltyIsRejected() {
        var score = new UserCategoryScore(new UserProfile("sub", "user", "user@example.org"), 1L);
        score.setMqPoints(2);
        score.applyMqPenalty(5);
        score.addDqPoints(4);
        assertEquals(3, score.getPendingMqPenalty());
        assertEquals(4, score.getDqPoints());
        score.addMqPoints(5);
        assertEquals(2, score.getMqPoints());
        assertEquals(0, score.getPendingMqPenalty());
        assertThrows(IllegalArgumentException.class, () -> score.applyDqPenalty(-1));
        assertThrows(IllegalArgumentException.class, () -> score.applyMqPenalty(-1));
    }
}
