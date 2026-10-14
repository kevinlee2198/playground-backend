package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.core.domain.Game;

/** @param created false when the occurrence was already materialized and {@code game} is the existing one */
public record MaterializationResult(Game game, boolean created) {}
