package com.wilton.playground.league.competition.controller.dto.error;

public record StaleWriteError(String message, String entityName, Long entityId) {}
