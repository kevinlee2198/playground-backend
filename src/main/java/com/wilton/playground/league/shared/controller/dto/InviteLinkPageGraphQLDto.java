package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.common.shared.SportType;

public record InviteLinkPageGraphQLDto(
        CommunityPreviewGraphQLDto community,
        SportType sport,
        boolean namesArePublic,
        InviteLinkTeamGraphQLDto team,
        InviteLinkTeamGraphQLDto viewerTeam,
        boolean canBeCaptain) {}
