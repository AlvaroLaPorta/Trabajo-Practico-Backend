package ar.edu.debates.common.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Cross-service count contract. Enum-like values stay strings to avoid sharing context enums. */
public record VotingTally(String state, Result result, Session suddenDeathSession,
                          Instant mediatorRatingClosesAt) {
    public record Result(UUID debateId, String outcome, String winnerUserSub,
                         Instant calculatedAt, List<Entry> entries) { }
    public record Entry(String targetUserSub, long voteCount, BigDecimal voteShare, int placement) { }
    public record Session(UUID id, UUID debateId, int sessionNumber, boolean suddenDeath, String state,
                          Instant openedAt, Instant expiresAt, Instant closedAt) { }
}
