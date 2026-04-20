package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.OwnerType;

/**
 * GraphQL {@code OwnerRefInput @oneOf} — exactly one of {@code leagueId} or {@code groupId} is
 * set.
 */
public record OwnerRefInputGraphQLDto(Long leagueId, Long groupId) {

    /** Discriminates {@link OwnerType} from whichever oneOf field is populated. */
    public OwnerType ownerType() {
        return leagueId != null ? OwnerType.LEAGUE : OwnerType.GROUP;
    }

    /** Returns the populated owner id from the oneOf (league or group). */
    public Long ownerId() {
        return leagueId != null ? leagueId : groupId;
    }
}
