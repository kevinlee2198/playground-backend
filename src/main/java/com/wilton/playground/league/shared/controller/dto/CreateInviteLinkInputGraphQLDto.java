package com.wilton.playground.league.shared.controller.dto;

import java.time.Instant;

public record CreateInviteLinkInputGraphQLDto(OwnerRefInputGraphQLDto owner, Integer maxUses, Instant expiresAt) {}
