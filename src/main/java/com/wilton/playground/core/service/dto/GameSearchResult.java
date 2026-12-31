package com.wilton.playground.core.service.dto;

import java.time.Instant;

public record GameSearchResult(Long id, Instant playedAt, Double distance, Boolean logged) {}
