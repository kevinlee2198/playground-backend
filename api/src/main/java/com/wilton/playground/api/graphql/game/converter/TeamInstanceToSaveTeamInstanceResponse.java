package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.SaveTeamInstanceResponse;
import com.wilton.playground.domain.game.TeamInstance;
import org.springframework.core.convert.converter.Converter;

import java.util.stream.Collectors;

public class TeamInstanceToSaveTeamInstanceResponse implements Converter<TeamInstance, SaveTeamInstanceResponse> {
    @Override
    public SaveTeamInstanceResponse convert(TeamInstance source) {
        PlayerToPlayerGraphQLDto playerConverter = new PlayerToPlayerGraphQLDto();
        SaveTeamInstanceResponse destination = new SaveTeamInstanceResponse();
        destination.setId(source.getId());
        destination.setName(source.getName());
        destination.setDescription(source.getDescription());
        destination.setPlayers(source.getPlayers()
                .stream()
                .map(playerConverter::convert)
                .collect(Collectors.toList()));
        destination.setAttributes(source.getAttributes());
        return destination;
    }
}
