package com.wilton.playground.core.service.dto;

public record LogGameAthleteRequest(Long userId, Long guestId, String newGuestName, Long memberId) {}
