package com.wilton.playground.api.graphql.statistic.service;

import com.wilton.playground.api.graphql.statistic.dto.SaveBasketballBoxScoreInput;
import com.wilton.playground.api.graphql.statistic.dto.SaveBasketballBoxScoreResponse;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Set;

public interface BasketballBoxScoreMutation {
    /**
     * Save a basketball box score for a player in a game
     * @param principal the user saving the box score
     * @param input the basketball box score to be saved
     * @return the saved basketball box score
     */
    SaveBasketballBoxScoreResponse saveBasketballBoxScore(Jwt principal, SaveBasketballBoxScoreInput input);

    /**
     * Save basketball box scores for players in a game
     * @param input the basketball box score to be saved
     * @return the saved basketball box score
     */
    List<SaveBasketballBoxScoreResponse> saveBasketballBoxScores(Set<SaveBasketballBoxScoreInput> input);
}
