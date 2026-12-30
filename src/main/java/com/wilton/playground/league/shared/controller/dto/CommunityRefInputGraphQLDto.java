package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.CommunityKind;

public record CommunityRefInputGraphQLDto(Long leagueId, Long groupId, Long organizationId) {

    public CommunityKind kind() {
        if (leagueId != null) {
            return CommunityKind.LEAGUE;
        }
        return groupId != null ? CommunityKind.GROUP : CommunityKind.ORGANIZATION;
    }

    public Long id() {
        return switch (kind()) {
            case LEAGUE -> leagueId;
            case GROUP -> groupId;
            case ORGANIZATION -> organizationId;
        };
    }
}
