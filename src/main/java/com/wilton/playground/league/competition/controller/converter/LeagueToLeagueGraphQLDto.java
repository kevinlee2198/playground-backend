package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class LeagueToLeagueGraphQLDto implements Converter<League, LeagueGraphQLDto> {

    @Override
    public @Nullable LeagueGraphQLDto convert(League source) {
        LeagueGraphQLDto dto = new LeagueGraphQLDto();
        dto.setId(source.getId());
        dto.setOrganizationId(source.getOrganizationId());
        dto.setSlug(source.getSlug());
        dto.setName(source.getName());
        dto.setSportType(source.getSportType());
        dto.setSportSubtype(source.getSportSubtype());
        dto.setDescription(source.getDescription());
        dto.setVisibility(source.getVisibility());
        dto.setStatus(source.getStatus());
        dto.setTimezone(source.getTimezone());
        dto.setChatRoomId(source.getChatRoomId());
        dto.setLogoResourceId(source.getLogoResourceId());
        dto.setCreatedByUserId(source.getCreatedByUserId());
        dto.setVersion(source.getVersion());
        dto.setGameDefaults(source.getGameDefaults());
        return dto;
    }
}
