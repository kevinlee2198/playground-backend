package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.domain.game.TeamInstance;
import org.springframework.core.convert.converter.Converter;

import java.util.stream.Collectors;

public class TeamInstanceToTeamInstanceGraphQLDto implements Converter<TeamInstance, TeamInstanceGraphQLDto> {
    @Override
    public TeamInstanceGraphQLDto convert(TeamInstance source) {
        PlayerToPlayerGraphQLDto playerConverter = new PlayerToPlayerGraphQLDto();

        return new TeamInstanceGraphQLDto(
                source.getId(),
                source.getName(),
                source.getDescription(),
                source.getPlayers().stream()
                        .map(playerConverter::convert)
                        .collect(Collectors.toList()),
                source.getAttributes()
        );
    }
}
