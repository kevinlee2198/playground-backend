package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.TeamGraphQLDto;
import com.wilton.playground.core.domain.Team;
import org.springframework.core.convert.converter.Converter;

public class TeamToTeamGraphQLDto implements Converter<Team, TeamGraphQLDto> {

    @Override
    public TeamGraphQLDto convert(Team source) {
        TeamGraphQLDto destination = new TeamGraphQLDto();
        destination.setId(source.getId());
        destination.setName(source.getName());
        destination.setDescription(source.getDescription());
        destination.setAttributes(source.getAttributes());
        return destination;
    }
}
