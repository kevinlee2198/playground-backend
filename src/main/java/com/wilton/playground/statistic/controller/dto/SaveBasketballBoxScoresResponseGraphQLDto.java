package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public class SaveBasketballBoxScoresResponseGraphQLDto {
    private List<BasketballBoxScoreGraphQLDto> basketballBoxScores;

    public List<BasketballBoxScoreGraphQLDto> getBasketballBoxScores() {
        return basketballBoxScores;
    }

    public void setBasketballBoxScores(List<BasketballBoxScoreGraphQLDto> basketballBoxScores) {
        this.basketballBoxScores = basketballBoxScores;
    }
}
