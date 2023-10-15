package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.TeamDto;
import com.wilton.playground.game.domain.Team;
import org.springframework.core.convert.converter.Converter;

import java.util.stream.Collectors;

public class TeamToTeamDtoResponseFull implements Converter<Team, TeamDto.Response.Full> {
    @Override
    public TeamDto.Response.Full convert(Team source) {
        PlayerToPlayerDtoResponseFull playerConverter = new PlayerToPlayerDtoResponseFull();

        return new TeamDto.Response.Full(
                source.getId(),
                source.getName(),
                source.getDescription(),
                source.getPlayers().stream()
                        .map(playerConverter::convert)
                        .collect(Collectors.toSet()));
    }
}
