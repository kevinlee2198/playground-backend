package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.controller.dto.BasketballBoxScoreGraphQLDto;
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import org.springframework.core.convert.converter.Converter;

public class BasketballBoxScoreToBasketballBoxScoreGraphQLDto
        implements Converter<BasketballBoxScore, BasketballBoxScoreGraphQLDto> {
    @Override
    public BasketballBoxScoreGraphQLDto convert(BasketballBoxScore source) {
        BasketballBoxScoreGraphQLDto destination = new BasketballBoxScoreGraphQLDto();
        destination.setId(source.getId());
        destination.setPlayerId(source.getPlayer().getId());
        destination.setGameId(source.getGame().getId());
        destination.setDefensiveRebounds(source.getDefensiveRebounds());
        destination.setOffensiveRebounds(source.getOffensiveRebounds());
        destination.setTotalRebounds(source.getTotalRebounds());
        destination.setAssists(source.getAssists());
        destination.setSteals(source.getSteals());
        destination.setBlocks(source.getBlocks());
        destination.setTurnovers(source.getTurnovers());
        destination.setPersonalFouls(source.getPersonalFouls());
        destination.setPoints(source.getPoints());
        if (source.getFieldGoals() != null) {
            destination.setFieldGoalsMade(source.getFieldGoals().getMade());
            destination.setFieldGoalsAttempted(source.getFieldGoals().getAttempted());
            destination.setFieldGoalPercentage(source.getFieldGoals().getPercentage());
        }
        if (source.getThreePointers() != null) {
            destination.setThreePointersMade(source.getThreePointers().getMade());
            destination.setThreePointersAttempted(source.getThreePointers().getAttempted());
            destination.setThreePointerPercentage(source.getThreePointers().getPercentage());
        }
        if (source.getTwoPointers() != null) {
            destination.setTwoPointersMade(source.getTwoPointers().getMade());
            destination.setTwoPointersAttempted(source.getTwoPointers().getAttempted());
            destination.setTwoPointerPercentage(source.getTwoPointers().getPercentage());
        }
        if (source.getFreeThrows() != null) {
            destination.setFreeThrowsMade(source.getFreeThrows().getMade());
            destination.setFreeThrowsAttempted(source.getFreeThrows().getAttempted());
            destination.setFreeThrowPercentage(source.getFreeThrows().getPercentage());
        }
        return destination;
    }
}
