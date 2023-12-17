package com.wilton.playground.game.converter;

import com.wilton.playground.domain.game.Team;
import com.wilton.playground.game.service.dto.TeamSaveRequest;
import org.springframework.core.convert.converter.Converter;

public class TeamSaveRequestToTeam implements Converter<TeamSaveRequest, Team> {
    @Override
    public Team convert(TeamSaveRequest source) {
        Team team = new Team();
        team.setId(source.getId());
        team.setName(source.getName());
        team.setDescription(source.getDescription());
        return team;
    }
}
