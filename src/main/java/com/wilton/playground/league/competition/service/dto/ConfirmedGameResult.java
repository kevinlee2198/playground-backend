package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.domain.GameResult;

/** A confirmed result together with the game, now FINALIZED, that confirming moved. */
public record ConfirmedGameResult(GameResult result, Game game) {}
