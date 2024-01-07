package com.wilton.playground.api.game.statistic.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

@RestController
@RequestMapping("/api/game/score")
public class GameScoreController {

    @GetMapping
    public void getGamesAndScores(@RequestParam(name = "game_ids") Set<Long> gameIds) {

    }
}
