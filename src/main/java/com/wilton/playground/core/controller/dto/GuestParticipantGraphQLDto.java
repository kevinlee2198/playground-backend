package com.wilton.playground.core.controller.dto;

public record GuestParticipantGraphQLDto(Long id, String displayName, Long addedByUserId, Integer gameCount) {}
