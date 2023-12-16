package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.TeamInstanceDto;
import com.wilton.playground.domain.game.TeamInstance;
import org.springframework.core.convert.converter.Converter;

import java.util.stream.Collectors;

public class TeamInstanceToTeamInstanceDtoResponseFull implements Converter<TeamInstance, TeamInstanceDto.Response.Public> {
    @Override
    public TeamInstanceDto.Response.Public convert(TeamInstance source) {
        PlayerToPlayerDtoResponseFull playerConverter = new PlayerToPlayerDtoResponseFull();

        return new TeamInstanceDto.Response.Public(
                source.getId(),
                source.getName(),
                source.getDescription(),
                source.getPlayers().stream()
                        .map(playerConverter::convert)
                        .collect(Collectors.toSet()),
                source.getTeam() == null ? null : source.getTeam().getId(),
                source.getAttributes());
    }
}