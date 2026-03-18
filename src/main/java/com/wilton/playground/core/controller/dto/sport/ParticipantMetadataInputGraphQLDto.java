package com.wilton.playground.core.controller.dto.sport;

public record ParticipantMetadataInputGraphQLDto(
        BaseballParticipantMetadataInputGraphQLDto baseball,
        BasketballParticipantMetadataInputGraphQLDto basketball,
        TennisParticipantMetadataInputGraphQLDto tennis,
        FootballParticipantMetadataInputGraphQLDto football,
        PickleballParticipantMetadataInputGraphQLDto pickleball) {}
