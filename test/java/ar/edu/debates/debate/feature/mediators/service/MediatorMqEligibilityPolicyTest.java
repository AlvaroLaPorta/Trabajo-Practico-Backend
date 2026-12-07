package ar.edu.debates.debate.feature.mediators.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MediatorMqEligibilityPolicyTest {
    @Test
    void mapsAverageDqToSameOrLowerMqStage() {
        assertEquals(0, MediatorMqEligibilityPolicy.minimumMqForAverageDq(0));
        assertEquals(0, MediatorMqEligibilityPolicy.minimumMqForAverageDq(2_399));
        assertEquals(2_400, MediatorMqEligibilityPolicy.minimumMqForAverageDq(2_400));
        assertEquals(3_600, MediatorMqEligibilityPolicy.minimumMqForAverageDq(3_600));
        assertEquals(6_000, MediatorMqEligibilityPolicy.minimumMqForAverageDq(6_000));
        assertEquals(10_800, MediatorMqEligibilityPolicy.minimumMqForAverageDq(10_800));
    }
}
