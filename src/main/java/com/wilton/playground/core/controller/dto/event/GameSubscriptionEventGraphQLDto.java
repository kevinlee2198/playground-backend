package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;

public sealed interface GameSubscriptionEventGraphQLDto
        permits GameStartedEventGraphQLDto,
                GameEndedEventGraphQLDto,
                GameResultsFinalizedEventGraphQLDto,
                GameResultsUnfinalizedEventGraphQLDto,
                GameScoreUpdatedEventGraphQLDto,
                GameParticipantAddedEventGraphQLDto,
                GameParticipantRemovedEventGraphQLDto,
                TeamRosterUpdatedEventGraphQLDto,
                BoxScoreSavedEventGraphQLDto {
    Long gameId();

    Instant occurredAt();
}
