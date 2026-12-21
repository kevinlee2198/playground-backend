package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.GameResultGraphQLDto;
import com.wilton.playground.league.competition.domain.GameResult;
import org.springframework.core.convert.converter.Converter;

public class GameResultToGameResultGraphQLDto implements Converter<GameResult, GameResultGraphQLDto> {

    @Override
    public GameResultGraphQLDto convert(GameResult source) {
        return new GameResultGraphQLDto(
                source.getId(),
                source.getReportedById(),
                source.getReportedAt(),
                source.getConfirmedById(),
                source.getConfirmedAt(),
                source.getForfeitWinnerTeamInstanceId());
    }
}
