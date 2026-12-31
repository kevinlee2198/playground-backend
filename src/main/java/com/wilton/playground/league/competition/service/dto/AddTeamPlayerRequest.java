package com.wilton.playground.league.competition.service.dto;

import java.util.UUID;

/** Exactly one of {@code memberId} and {@code name} is set. */
public record AddTeamPlayerRequest(Long teamId, Long memberId, String name, UUID requestId) {}
