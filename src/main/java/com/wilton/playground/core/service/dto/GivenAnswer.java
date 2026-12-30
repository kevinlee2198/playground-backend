package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.GameAnswer;

/** What an athlete of a game answered, as it is stored. {@code userId} and {@code answer} may be null. */
public record GivenAnswer(Long athleteId, Long gameId, Long userId, GameAnswer answer) {}
