package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import org.springframework.core.convert.converter.Converter;

public class LeagueToLeagueGraphQLDto implements Converter<League, LeagueGraphQLDto> {

    @Override
    public LeagueGraphQLDto convert(League source) {
        LeagueGraphQLDto dto = new LeagueGraphQLDto();
        dto.setId(source.getId());
        dto.setOrganizationId(source.getOrganizationId());
        dto.setName(source.getName());
        dto.setSportType(source.getSportType());
        dto.setSportSubtype(source.getSportSubtype());
        dto.setDescription(source.getDescription());
        dto.setVisibility(source.getVisibility());
        dto.setStatEntryMode(source.getStatEntryMode());
        dto.setStatus(source.isArchived() ? LeagueStatus.ARCHIVED : LeagueStatus.ACTIVE);
        dto.setArchivedAt(source.getArchivedAt());
        dto.setTimezone(source.getTimezone());
        dto.setCreatedByUserId(source.getCreatedByUserId());
        dto.setGameDefaults(source.getGameDefaults());
        return dto;
    }
}
