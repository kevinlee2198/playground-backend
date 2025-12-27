package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.TeamInstancesGraphQLDto;
import com.wilton.playground.core.domain.TeamInstance;
import org.springframework.core.convert.converter.Converter;

public class TeamInstanceToTeamGraphQLDto implements Converter<TeamInstance, TeamInstancesGraphQLDto> {

    @Override
    public TeamInstancesGraphQLDto convert(TeamInstance source) {
        TeamInstancesGraphQLDto destination = new TeamInstancesGraphQLDto();
        destination.setId(source.getId());
        destination.setName(source.getName());
        destination.setDescription(source.getDescription());
        destination.setAttributes(source.getAttributes());
        return destination;
    }
}
