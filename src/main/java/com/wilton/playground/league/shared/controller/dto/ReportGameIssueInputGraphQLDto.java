package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.GameIssueConcernType;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ReportGameIssueInputGraphQLDto(
        @NotNull UUID requestId, Long gameId, GameIssueConcernType concernType, String note) {}
