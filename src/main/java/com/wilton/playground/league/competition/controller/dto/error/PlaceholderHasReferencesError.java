package com.wilton.playground.league.competition.controller.dto.error;

public record PlaceholderHasReferencesError(String message, Long playerId, int referenceCount) {}
