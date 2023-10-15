package com.wilton.playground.api.statistic.controller;

import com.wilton.playground.api.statistic.controller.dto.BasketballBoxScoreDto;
import com.wilton.playground.api.statistic.service.BasketballBoxScoreApiService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/statistics/basketball/boxscore")
public class BasketballBoxScoreController {
    private final BasketballBoxScoreApiService basketballBoxScoreApiService;

    @Autowired
    public BasketballBoxScoreController(BasketballBoxScoreApiService basketballBoxScoreApiService) {
        this.basketballBoxScoreApiService = basketballBoxScoreApiService;
    }

    @GetMapping
    public Page<BasketballBoxScoreDto.Response.Full> getBoxScoreStatistics(@RequestParam(name = "game_ids", required = false) List<Long> gameIds,
                                                                           @RequestParam(name = "player_ids", required = false) List<Long> playerIds,
                                                                           Pageable pageable) {
        return basketballBoxScoreApiService.getBoxScores(gameIds, playerIds, pageable);
    }

    @PutMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'USER')")
    public BasketballBoxScoreDto.Response.Full saveBoxScoreStatistic(@Validated @RequestBody BasketballBoxScoreDto.Request.Save model) {
        return basketballBoxScoreApiService.saveBasketballBoxScore(model);
    }

    @DeleteMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'USER')")
    public void deleteBoxScoreStatistic(@RequestParam(name = "game_ids", required = false) Set<Long> gameIds,
                                        @RequestParam(name = "player_ids", required = false) Set<Long> playerIds) {
        basketballBoxScoreApiService.deleteBasketballBoxScore(gameIds, playerIds);
    }
}
