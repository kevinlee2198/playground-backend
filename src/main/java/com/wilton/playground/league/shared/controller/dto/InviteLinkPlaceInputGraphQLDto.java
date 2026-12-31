package com.wilton.playground.league.shared.controller.dto;

public record InviteLinkPlaceInputGraphQLDto(Long leagueId, Long groupId, Long organizationId, Long teamId) {

    public CommunityRefInputGraphQLDto community() {
        return new CommunityRefInputGraphQLDto(leagueId, groupId, organizationId);
    }
}
