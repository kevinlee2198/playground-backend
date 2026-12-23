package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;

public sealed interface GameSubscriptionEventGraphQLDto
        permits GameSubscriptionStartedEventGraphQLDto,
                GameStartedEventGraphQLDto,
                GameEndedEventGraphQLDto,
                GameResultsFinalizedEventGraphQLDto,
                GameResultsUnfinalizedEventGraphQLDto,
                GameResultChangedEventGraphQLDto,
                GameCancelledEventGraphQLDto,
                GameScoreUpdatedEventGraphQLDto,
                GameParticipantAddedEventGraphQLDto,
                GameParticipantRemovedEventGraphQLDto,
                TeamRosterUpdatedEventGraphQLDto,
                GameUpdatedEventGraphQLDto,
                BasketballStatsSavedEventGraphQLDto {
    Long gameId();

    Instant occurredAt();
}
