package com.wilton.playground.api.graphql.statistic.service;

import com.wilton.playground.api.graphql.statistic.dto.SaveBasketballBoxScoreInput;
import com.wilton.playground.api.graphql.statistic.dto.SaveBasketballBoxScoreResponse;
import org.springframework.security.oauth2.jwt.Jwt;

public interface BasketballBoxScoreMutation {
    /**
     * Save a basketball box score for a player in a game
     * @param principal the user saving the box score
     * @param input the bas
     * @return the saved basketball box score
     */
    SaveBasketballBoxScoreResponse saveBasketballBoxScore(Jwt principal, SaveBasketballBoxScoreInput input);
}
