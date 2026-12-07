package ar.edu.debates.user.feature.scoring.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EloCalculatorTest {
    @Test
    void awardsTwentyFivePointsToEachSideOfAnEvenOneVsOneMatchDuringInitialGames() {
        List<DebateResultCommand.ParticipantResult> participants = List.of(
                new DebateResultCommand.ParticipantResult("winner", 1),
                new DebateResultCommand.ParticipantResult("loser", 2));

        Map<String, Integer> deltas = EloCalculator.calculateDeltas(
                participants, Map.of("winner", 1000, "loser", 1000), false);

        assertEquals(25, deltas.get("winner"));
        assertEquals(-25, deltas.get("loser"));
    }

    @Test
    void scoresAnOverallDrawAsHalfAPointAgainstEveryOpponent() {
        List<DebateResultCommand.ParticipantResult> participants = List.of(
                new DebateResultCommand.ParticipantResult("first", 1),
                new DebateResultCommand.ParticipantResult("second", 1));

        Map<String, Integer> deltas = EloCalculator.calculateDeltas(
                participants, Map.of("first", 1000, "second", 1000), true);

        assertEquals(0, deltas.get("first"));
        assertEquals(0, deltas.get("second"));
    }

    @Test
    void RN_ELO_08_addsFiveToKAtBothInclusiveRatingDifferenceLimits() {
        assertEquals(41, calculateWinnerDelta(190));
        assertEquals(42, calculateWinnerDelta(200));
    }

    @Test
    void RN_ELO_08_doesNotAddFiveOutsideRatingDifferenceLimits() {
        assertEquals(37, calculateWinnerDelta(189));
        assertEquals(38, calculateWinnerDelta(201));
    }

    @Test
    void RN_ELO_09_distributesThreeDistinctPlacementsAndPreservesTheEloTotal() {
        List<DebateResultCommand.ParticipantResult> participants = List.of(
                new DebateResultCommand.ParticipantResult("first", 1),
                new DebateResultCommand.ParticipantResult("second", 2),
                new DebateResultCommand.ParticipantResult("third", 3));

        Map<String, Integer> deltas = EloCalculator.calculateDeltas(
                participants, Map.of("first", 1000, "second", 1000, "third", 1000), false);

        assertEquals(20, deltas.get("first"));
        assertEquals(-4, deltas.get("second"));
        assertEquals(-16, deltas.get("third"));
        assertEquals(0, deltas.values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void fourDistinctPlacementsUsePairwiseElo() {
        assertEquals(Map.of("a", 25, "b", 8, "c", -8, "d", -25),
                EloCalculator.calculateDeltas(placements(1, 2, 3, 4),
                        Map.of("a", 100, "b", 100, "c", 100, "d", 100), false));
    }

    @Test
    void aPartialTieOnlyDrawsThePairThatSharesAPlacement() {
        assertEquals(Map.of("a", 25, "b", 0, "c", 0, "d", -25),
                EloCalculator.calculateDeltas(placements(1, 2, 2, 4),
                        Map.of("a", 100, "b", 100, "c", 100, "d", 100), false));
        assertEquals(Map.of("a", 17, "b", 17, "c", -17, "d", -17),
                EloCalculator.calculateDeltas(placements(1, 1, 3, 3),
                        Map.of("a", 100, "b", 100, "c", 100, "d", 100), true));
        assertEquals(Map.of("a", 25, "b", -12, "c", -12),
                EloCalculator.calculateDeltas(placements(1, 2, 2),
                        Map.of("a", 100, "b", 100, "c", 100), false));
    }

    private static List<DebateResultCommand.ParticipantResult> placements(int... places) {
        return java.util.stream.IntStream.range(0, places.length)
                .mapToObj(i -> new DebateResultCommand.ParticipantResult(String.valueOf((char) ('a' + i)), places[i]))
                .toList();
    }

    private static int calculateWinnerDelta(int ratingDifference) {
        List<DebateResultCommand.ParticipantResult> participants = List.of(
                new DebateResultCommand.ParticipantResult("lower", 1),
                new DebateResultCommand.ParticipantResult("higher", 2));
        return EloCalculator.calculateDeltas(participants,
                Map.of("lower", 1000, "higher", 1000 + ratingDifference), false)
                .get("lower");
    }
}
