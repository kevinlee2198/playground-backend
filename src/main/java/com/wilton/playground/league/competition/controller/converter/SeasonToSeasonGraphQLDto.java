package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.domain.Season;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SeasonToSeasonGraphQLDto implements Converter<Season, SeasonGraphQLDto> {

    @Override
    public @Nullable SeasonGraphQLDto convert(Season source) {
        SeasonGraphQLDto dto = new SeasonGraphQLDto();
        dto.setId(source.getId());
        dto.setLeagueId(source.getLeagueId());
        dto.setName(source.getName());
        dto.setStatus(source.getStatus());
        dto.setStartDate(source.getStartDate());
        dto.setEndDate(source.getEndDate());
        dto.setVersion(source.getVersion());
        return dto;
    }
}
