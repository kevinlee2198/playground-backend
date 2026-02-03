package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.TeamInstance;
import org.springframework.core.convert.converter.Converter;

public class TeamInstanceToTeamGraphQLDto implements Converter<TeamInstance, TeamInstanceGraphQLDto> {

    @Override
    public TeamInstanceGraphQLDto convert(TeamInstance source) {
        TeamInstanceGraphQLDto destination = new TeamInstanceGraphQLDto();
        destination.setId(source.getId());
        destination.setName(source.getName());
        destination.setDescription(source.getDescription());
        destination.setSportType(source.getGame().getSportType());
        return destination;
    }
}
