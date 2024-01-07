package com.wilton.playground.api.game.statistic.converter;

import com.wilton.playground.api.game.converter.PlayerToPlayerDtoResponseFull;
import com.wilton.playground.api.game.statistic.controller.dto.BasketballBoxScoreDto;
import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import org.springframework.core.convert.converter.Converter;

public class BasketballBoxScoreToBasketBoxScoreDtoResponseFull implements Converter<BasketballBoxScore, BasketballBoxScoreDto.Response.Full> {
    @Override
    public BasketballBoxScoreDto.Response.Full convert(BasketballBoxScore source) {
        return new BasketballBoxScoreDto.Response.Full(
                new PlayerToPlayerDtoResponseFull().convert(source.getPlayer()),
                source.getGame().getId(),
                source.getDefensiveRebounds(),
                source.getOffensiveRebounds(),
                source.getTotalRebounds(),
                source.getAssists(),
                source.getSteals(),
                source.getBlocks(),
                source.getTurnovers(),
                source.getPersonalFouls(),
                source.getPoints(),
                source.getFieldGoals().getMade(),
                source.getFieldGoals().getAttempted(),
                source.getFieldGoals().getPercentage(),
                source.getThreePointers().getMade(),
                source.getThreePointers().getAttempted(),
                source.getThreePointers().getPercentage(),
                source.getTwoPointers().getMade(),
                source.getTwoPointers().getAttempted(),
                source.getTwoPointers().getPercentage(),
                source.getFreeThrows().getMade(),
                source.getFreeThrows().getAttempted(),
                source.getFreeThrows().getPercentage()
        );
    }
}
