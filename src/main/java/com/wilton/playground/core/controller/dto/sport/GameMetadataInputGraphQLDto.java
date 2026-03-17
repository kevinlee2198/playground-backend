package com.wilton.playground.core.controller.dto.sport;

public record GameMetadataInputGraphQLDto(
        BasketballGameMetadataInputGraphQLDto basketball,
        TennisGameMetadataInputGraphQLDto tennis,
        FootballGameMetadataInputGraphQLDto football,
        PickleballGameMetadataInputGraphQLDto pickleball) {}
