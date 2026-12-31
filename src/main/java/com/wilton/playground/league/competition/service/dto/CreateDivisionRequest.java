package com.wilton.playground.league.competition.service.dto;

import java.util.UUID;

public record CreateDivisionRequest(UUID requestId, Long seasonId, String name) {}
