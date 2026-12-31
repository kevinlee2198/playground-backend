package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import org.springframework.core.convert.converter.Converter;

public class LeagueTeamToLeagueTeamGraphQLDto implements Converter<LeagueTeam, LeagueTeamGraphQLDto> {

    @Override
    public LeagueTeamGraphQLDto convert(LeagueTeam source) {
        LeagueTeamGraphQLDto dto = new LeagueTeamGraphQLDto();
        dto.setId(source.getId());
        dto.setSeasonId(source.getSeasonId());
        dto.setDivisionId(source.getDivisionId());
        dto.setName(source.getName());
        dto.setColor(source.getColor());
        dto.setCaptainUserId(source.getCaptainUserId());
        dto.setArchivedAt(source.getArchivedAt());
        dto.setVersion(source.getVersion());
        return dto;
    }
}
