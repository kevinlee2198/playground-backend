package com.wilton.playground.league.competition.service.dto;

import java.util.UUID;

public record AddTeamPlayerRequest(Long teamId, Long memberId, String name, String number, UUID requestId) {}
