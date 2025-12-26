package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveTeamsInputGraphQLDto(@NotNull Long gameId, List<SaveTeamRequestGraphQLDto> teams) {}
