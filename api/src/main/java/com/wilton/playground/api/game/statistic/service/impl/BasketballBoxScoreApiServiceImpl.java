package com.wilton.playground.api.game.statistic.service.impl;

import com.wilton.playground.api.game.statistic.controller.dto.BasketballBoxScoreDto;
import com.wilton.playground.api.game.statistic.service.BasketballBoxScoreApiService;
import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import com.wilton.playground.game.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.game.statistic.service.dto.BasketballBoxScoreSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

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
}
