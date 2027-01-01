package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.GameIssueConcernType;
import java.util.UUID;

public record ReportGameIssueRequest(UUID requestId, Long gameId, GameIssueConcernType concernType, String note) {}
