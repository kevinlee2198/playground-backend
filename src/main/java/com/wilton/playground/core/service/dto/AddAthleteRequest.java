package com.wilton.playground.core.service.dto;

import java.util.UUID;

public record AddAthleteRequest(
        UUID requestId,
        Long gameId,
        Long sideId,
        Long userId,
        String guestName,
        Long guestId,
        Long memberId,
        String token) {}
