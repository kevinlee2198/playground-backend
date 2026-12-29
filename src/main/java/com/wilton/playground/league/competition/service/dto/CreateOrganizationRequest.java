package com.wilton.playground.league.competition.service.dto;

import java.util.UUID;

public record CreateOrganizationRequest(UUID requestId, String name, String description) {}
