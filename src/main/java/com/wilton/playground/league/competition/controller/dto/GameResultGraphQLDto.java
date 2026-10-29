package com.wilton.playground.league.competition.controller.dto;

import java.time.Instant;

/**
 * Deliberately a plain class with identity equality, not a record. {@code GameResult} fields are resolved by
 * {@code @BatchMapping}s keyed on this DTO (notably the score-derived {@code winnerTeamInstance}); value equality
 * would let a DataLoader cache serve a stale winner on later {@code gameEvents} pushes of one subscription.
 */
public final class GameResultGraphQLDto {

    private final Long id;
    private final Long reportedById;
    private final Instant reportedAt;
    private final Long confirmedById;
    private final Instant confirmedAt;
    private final Long forfeitWinnerTeamInstanceId;

    public GameResultGraphQLDto(
            Long id,
            Long reportedById,
            Instant reportedAt,
            Long confirmedById,
            Instant confirmedAt,
            Long forfeitWinnerTeamInstanceId) {
        this.id = id;
        this.reportedById = reportedById;
        this.reportedAt = reportedAt;
        this.confirmedById = confirmedById;
        this.confirmedAt = confirmedAt;
        this.forfeitWinnerTeamInstanceId = forfeitWinnerTeamInstanceId;
    }

    public Long id() {
        return id;
    }

    public Long reportedById() {
        return reportedById;
    }

    public Instant reportedAt() {
        return reportedAt;
    }

    public Long confirmedById() {
        return confirmedById;
    }

    public Instant confirmedAt() {
        return confirmedAt;
    }

    public Long forfeitWinnerTeamInstanceId() {
        return forfeitWinnerTeamInstanceId;
    }
}
