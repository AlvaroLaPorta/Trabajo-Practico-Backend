package ar.edu.debates.debate.feature.mediators.service;

/** MQ floor required to mediate a ranked debate, based on the average DQ stage. */
public final class MediatorMqEligibilityPolicy {
    private MediatorMqEligibilityPolicy() { }

    public static int minimumMqForAverageDq(int averageDq) {
        if (averageDq < 0) return 0;
        if (averageDq < 2_400) return 0;
        if (averageDq < 3_600) return 2_400;
        if (averageDq < 6_000) return 3_600;
        if (averageDq < 10_800) return 6_000;
        return 10_800;
    }
}
