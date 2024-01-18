package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.domain.game.TeamInstance;
import org.springframework.core.convert.converter.Converter;

public class TeamInstanceToTeamInstanceGraphQLDto implements Converter<TeamInstance, TeamInstanceGraphQLDto> {
    @Override
    public TeamInstanceGraphQLDto convert(TeamInstance source) {
        TeamInstanceGraphQLDto destination = new TeamInstanceGraphQLDto();
        destination.setId(source.getId());
        destination.setName(source.getName());
        destination.setDescription(source.getDescription());
        destination.setAttributes(source.getAttributes());
        return destination;
    }
}
