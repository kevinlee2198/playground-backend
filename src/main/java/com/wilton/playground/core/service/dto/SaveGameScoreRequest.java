package com.wilton.playground.core.service.dto;

import java.util.List;

public record SaveGameScoreRequest(Long gameId, List<SideScoreEntry> sides) {}
