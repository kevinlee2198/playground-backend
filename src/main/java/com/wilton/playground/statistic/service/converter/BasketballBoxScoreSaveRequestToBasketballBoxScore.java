package com.wilton.playground.statistic.service.converter;

import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.domain.basketball.GenericShotGroup;
import com.wilton.playground.statistic.service.dto.BasketballBoxScoreSaveRequest;
import org.springframework.core.convert.converter.Converter;

public class BasketballBoxScoreSaveRequestToBasketballBoxScore
        implements Converter<BasketballBoxScoreSaveRequest, BasketballBoxScore> {
    @Override
    public BasketballBoxScore convert(BasketballBoxScoreSaveRequest source) {
        BasketballBoxScore basketballBoxScore = new BasketballBoxScore();

        GenericShotGroup fieldGoals = new GenericShotGroup(
                source.getFieldGoalsMade(), source.getFieldGoalsAttempted(), source.getFieldGoalPercentage());
        basketballBoxScore.setFieldGoals(fieldGoals);

        GenericShotGroup threePointers = new GenericShotGroup(
                source.getThreePointersMade(), source.getThreePointersAttempted(), source.getThreePointerPercentage());
        basketballBoxScore.setThreePointers(threePointers);

        GenericShotGroup twoPointers = new GenericShotGroup(
                source.getTwoPointersMade(), source.getTwoPointersAttempted(), source.getTwoPointerPercentage());
        basketballBoxScore.setTwoPointers(twoPointers);

        GenericShotGroup freeThrows = new GenericShotGroup(
                source.getFreeThrowsMade(), source.getFreeThrowsAttempted(), source.getFreeThrowPercentage());
        basketballBoxScore.setFreeThrows(freeThrows);

        basketballBoxScore.setOffensiveRebounds(source.getOffensiveRebounds());
        basketballBoxScore.setDefensiveRebounds(source.getDefensiveRebounds());
        basketballBoxScore.setTotalRebounds(source.getTotalRebounds());
        basketballBoxScore.setAssists(source.getAssists());
        basketballBoxScore.setSteals(source.getSteals());
        basketballBoxScore.setBlocks(source.getBlocks());
        basketballBoxScore.setTurnovers(source.getTurnovers());
        basketballBoxScore.setPersonalFouls(source.getPersonalFouls());
        basketballBoxScore.setPoints(source.getPoints());
        return basketballBoxScore;
    }
}
