package com.wilton.playground.core.service.dto;

public record OwnedGuest(Long id, String displayName, Long addedByUserId, int gameCount) {}
