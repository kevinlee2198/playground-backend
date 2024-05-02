package com.wilton.playground.api.graphql.statistic.service.impl;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsMutation;
import com.netflix.graphql.dgs.InputArgument;
import com.wilton.playground.api.graphql.statistic.dto.SaveBasketballBoxScoreInput;
import com.wilton.playground.api.graphql.statistic.dto.SaveBasketballBoxScoreResponse;
import com.wilton.playground.api.graphql.statistic.service.BasketballBoxScoreMutation;
import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import com.wilton.playground.game.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.game.statistic.service.dto.BasketballBoxScoreSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static java.util.stream.Collectors.toList;

@DgsComponent
public class BasketballBoxScoreMutationImpl implements BasketballBoxScoreMutation {
    private final BasketballBoxScoreService basketballBoxScoreService;
    private final ConversionService conversionService;

    @Autowired
    public BasketballBoxScoreMutationImpl(BasketballBoxScoreService basketballBoxScoreService, ConversionService conversionService) {
        this.basketballBoxScoreService = basketballBoxScoreService;
        this.conversionService = conversionService;
    }

    @Override
    @DgsMutation
    @PreAuthorize("isAuthenticated()")
    public SaveBasketballBoxScoreResponse saveBasketballBoxScore(@AuthenticationPrincipal Jwt principal, @InputArgument SaveBasketballBoxScoreInput input) {
        BasketballBoxScore basketballBoxScore = basketballBoxScoreService.saveBoxScore(conversionService.convert(input, BasketballBoxScoreSaveRequest.class));
        return conversionService.convert(basketballBoxScore, SaveBasketballBoxScoreResponse.class);
    }

    @Override
    @DgsMutation
    @PreAuthorize("isAuthenticated()")
    public List<SaveBasketballBoxScoreResponse> saveBasketballBoxScores(Set<SaveBasketballBoxScoreInput> input) {
        Set<BasketballBoxScoreSaveRequest> saveBasketballBoxScoreInputs = input.stream()
                .map(saveBasketballBoxScoreInput -> conversionService.convert(saveBasketballBoxScoreInput, BasketballBoxScoreSaveRequest.class))
                .collect(Collectors.toSet());
        List<BasketballBoxScore> basketballBoxScores = basketballBoxScoreService.saveBoxScores(saveBasketballBoxScoreInputs);
        return basketballBoxScores.stream()
                .map(basketballBoxScore -> conversionService.convert(basketballBoxScore, SaveBasketballBoxScoreResponse.class))
                .collect(toList());
    }
}
