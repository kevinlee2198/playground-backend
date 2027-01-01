package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.GameChangeAction;
import java.time.Instant;
import java.util.List;

public record ShownGameChange(
        Long id,
        GameChangeAction action,
        Long byUserId,
        Instant changedAt,
        Long winnerSideId,
        List<Integer> scoreBefore,
        List<Integer> scoreAfter,
        String note) {}
