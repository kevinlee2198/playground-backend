package com.wilton.playground.league.competition.controller.dto.error;

public record CaptainNotRosteredError(String message, Long teamId, Long userId) {}
