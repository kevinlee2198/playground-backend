package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.LeagueTeamRosterGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class LeagueTeamRosterToLeagueTeamRosterGraphQLDto
        implements Converter<LeagueTeamRoster, LeagueTeamRosterGraphQLDto> {

    @Override
    public @Nullable LeagueTeamRosterGraphQLDto convert(LeagueTeamRoster source) {
        LeagueTeamRosterGraphQLDto dto = new LeagueTeamRosterGraphQLDto();
        dto.setId(source.getId());
        dto.setTeamId(source.getTeamId());
        dto.setPlayerId(source.getPlayerId());
        dto.setAddedAt(source.getAddedAt());
        dto.setRemovedAt(source.getRemovedAt());
        return dto;
    }
}
