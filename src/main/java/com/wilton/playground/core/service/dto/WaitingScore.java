package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.GameSide;

public record WaitingScore(GameSide sentBy, boolean isDisputed) {}
