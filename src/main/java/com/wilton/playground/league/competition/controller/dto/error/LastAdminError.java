package com.wilton.playground.league.competition.controller.dto.error;

public record LastAdminError(String message, Long organizationId, Long leagueId, Long groupId) {}
