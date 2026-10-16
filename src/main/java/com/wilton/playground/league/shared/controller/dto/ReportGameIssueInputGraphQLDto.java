package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.GameIssueConcernType;
import jakarta.validation.constraints.Size;

public record ReportGameIssueInputGraphQLDto(
        Long gameId,
        GameIssueConcernType concernType,
        @Size(max = 1000) String note) {}
