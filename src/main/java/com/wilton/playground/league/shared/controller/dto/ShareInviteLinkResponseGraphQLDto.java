package com.wilton.playground.league.shared.controller.dto;

public record ShareInviteLinkResponseGraphQLDto(InviteLinkGraphQLDto inviteLink, String token) {

    @Override
    public String toString() {
        return "ShareInviteLinkResponseGraphQLDto[inviteLink=" + inviteLink + "]";
    }
}
