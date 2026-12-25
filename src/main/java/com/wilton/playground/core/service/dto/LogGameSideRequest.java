package com.wilton.playground.core.service.dto;

import java.util.List;

public record LogGameSideRequest(String name, List<GamePlayerRequest> players, SideScoreRequest score) {}
