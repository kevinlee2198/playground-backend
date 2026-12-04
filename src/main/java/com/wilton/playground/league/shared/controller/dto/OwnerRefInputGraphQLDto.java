package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.OwnerType;

public record OwnerRefInputGraphQLDto(Long leagueId, Long groupId) {

    public OwnerType ownerType() {
        return leagueId != null ? OwnerType.LEAGUE : OwnerType.GROUP;
    }

    public Long ownerId() {
        return leagueId != null ? leagueId : groupId;
    }
}
