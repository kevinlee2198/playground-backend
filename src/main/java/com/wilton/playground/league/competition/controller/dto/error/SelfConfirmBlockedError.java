package com.wilton.playground.league.competition.controller.dto.error;

public record SelfConfirmBlockedError(String message, Long gameId, Long userId) {}
