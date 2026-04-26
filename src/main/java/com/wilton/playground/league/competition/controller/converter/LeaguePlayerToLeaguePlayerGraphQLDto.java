package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.LeaguePlayerGraphQLDto;
import com.wilton.playground.league.competition.domain.LeaguePlayer;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class LeaguePlayerToLeaguePlayerGraphQLDto implements Converter<LeaguePlayer, LeaguePlayerGraphQLDto> {

    @Override
    public @Nullable LeaguePlayerGraphQLDto convert(LeaguePlayer source) {
        LeaguePlayerGraphQLDto dto = new LeaguePlayerGraphQLDto();
        dto.setId(source.getId());
        dto.setLeagueId(source.getLeagueId());
        dto.setUserId(source.getUserId());
        dto.setDisplayName(source.getDisplayName());
        dto.setStatus(source.getStatus());
        return dto;
    }
}
