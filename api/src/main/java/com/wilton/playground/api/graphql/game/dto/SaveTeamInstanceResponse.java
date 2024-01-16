package com.wilton.playground.api.graphql.game.dto;

import java.util.List;

public record SaveTeamInstanceResponse(
        Long id,
        String name,
        String description,
        List<PlayerGraphQLDto> players
) {
}
