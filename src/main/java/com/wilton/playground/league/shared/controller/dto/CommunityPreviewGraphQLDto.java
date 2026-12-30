package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.CommunityKind;

public record CommunityPreviewGraphQLDto(Long id, CommunityKind kind, String name) {

    public static CommunityPreviewGraphQLDto of(Community community) {
        return new CommunityPreviewGraphQLDto(community.getId(), community.getKind(), community.getName());
    }
}
