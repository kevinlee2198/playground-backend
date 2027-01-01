package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.GameSide;
import java.time.Instant;

public record WaitingScore(GameSide sentBy, Instant countsAt, boolean isDisputed) {}
