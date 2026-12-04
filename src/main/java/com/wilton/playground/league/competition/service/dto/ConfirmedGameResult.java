package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.domain.GameResult;

public record ConfirmedGameResult(GameResult result, Game game) {}
