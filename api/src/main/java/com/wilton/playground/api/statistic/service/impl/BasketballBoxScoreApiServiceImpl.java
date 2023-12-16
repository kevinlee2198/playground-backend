package com.wilton.playground.api.statistic.service.impl;

import com.wilton.playground.api.statistic.controller.dto.BasketballBoxScoreDto;
import com.wilton.playground.api.statistic.service.BasketballBoxScoreApiService;
import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.service.basketball.BasketballBoxScoreService;
import com.wilton.playground.statistic.service.basketball.dto.BasketballBoxScoreSaveRequest;
import com.wilton.playground.statistic.service.basketball.dto.BasketballTeamScore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class BasketballBoxScoreApiServiceImpl implements BasketballBoxScoreApiService {
    private final BasketballBoxScoreService basketballBoxScoreService;
    private final ConversionService conversionService;

    @Autowired
    public BasketballBoxScoreApiServiceImpl(BasketballBoxScoreService basketballBoxScoreService, ConversionService conversionService) {
        this.basketballBoxScoreService = basketballBoxScoreService;
        this.conversionService = conversionService;
    }

    @Override
    public Page<BasketballBoxScoreDto.Response.Full> getBoxScores(List<Long> gameIds, List<Long> playerIds, Pageable pageable) {
        return basketballBoxScoreService.getBoxScores(gameIds, playerIds, pageable)
                .map(boxScoreModel -> conversionService.convert(boxScoreModel, BasketballBoxScoreDto.Response.Full.class));
    }

    @Override
    public BasketballBoxScoreDto.Response.Full saveBasketballBoxScore(BasketballBoxScoreDto.Request.Save request) {
        BasketballBoxScore basketballBoxScore = basketballBoxScoreService.saveBoxScore(conversionService.convert(request, BasketballBoxScoreSaveRequest.class));
        return conversionService.convert(basketballBoxScore, BasketballBoxScoreDto.Response.Full.class);
    }

    @Override
    public void deleteBasketballBoxScore(Set<Long> gameIds, Set<Long> playerIds) {
        basketballBoxScoreService.deleteBoxScores(gameIds, playerIds);
    }

    @Override
    public Set<BasketballBoxScoreDto.Response.GameScore> getBasketballGameScores(Set<Long> gameIds) {
        return basketballBoxScoreService.getScores(gameIds)
                .stream()
                .map(gameScore -> new BasketballBoxScoreDto.Response.GameScore(gameScore.gameId(), convertTeamScores(gameScore.teamScores())))
                .collect(Collectors.toSet());
    }

    private Set<BasketballBoxScoreDto.Response.TeamScore> convertTeamScores(Set<BasketballTeamScore> teamScores) {
        return teamScores.stream()
                .map(teamScore -> new BasketballBoxScoreDto.Response.TeamScore(teamScore.teamInstanceId(), teamScore.points()))
                .collect(Collectors.toSet());
    }
}
