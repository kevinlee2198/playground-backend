package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.GameSide;
import org.springframework.core.convert.converter.Converter;

public class GameSideToTeamInstanceGraphQLDto implements Converter<GameSide, TeamInstanceGraphQLDto> {

    @Override
    public TeamInstanceGraphQLDto convert(GameSide source) {
        TeamInstanceGraphQLDto destination = new TeamInstanceGraphQLDto();
        destination.setId(source.getId());
        destination.setGameId(source.getGame().getId());
        destination.setName(source.getName());
        destination.setDescription(source.getDescription());
        return destination;
    }
}
