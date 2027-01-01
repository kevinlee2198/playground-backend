package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.common.shared.SportType;

public record InviteLinkPageGraphQLDto(
        CommunityPreviewGraphQLDto community,
        SportType sport,
        boolean namesArePublic,
        boolean viewerIsIn,
        InviteLinkTeamGraphQLDto team,
        InviteLinkTeamGraphQLDto viewerTeam,
        boolean canBeCaptain) {}
