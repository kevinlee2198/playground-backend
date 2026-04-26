package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.GameResultGraphQLDto;
import com.wilton.playground.league.competition.domain.GameResult;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class GameResultToGameResultGraphQLDto implements Converter<GameResult, GameResultGraphQLDto> {

    @Override
    public @Nullable GameResultGraphQLDto convert(GameResult source) {
        GameResultGraphQLDto dto = new GameResultGraphQLDto();
        dto.setId(source.getId());
        dto.setReportedById(source.getReportedById());
        dto.setReportedAt(source.getReportedAt());
        dto.setConfirmedById(source.getConfirmedById());
        dto.setConfirmedAt(source.getConfirmedAt());
        dto.setForfeitWinnerTeamInstanceId(source.getForfeitWinnerTeamInstanceId());
        return dto;
    }
}
