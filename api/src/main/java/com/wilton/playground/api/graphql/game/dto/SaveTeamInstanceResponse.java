package com.wilton.playground.api.graphql.game.dto;

import java.util.List;
import java.util.Map;

public record SaveTeamInstanceResponse(
        Long id,
        String name,
        String description,
        List<PlayerGraphQLDto> players,
        Map<String, Object> attributes
) {
}
