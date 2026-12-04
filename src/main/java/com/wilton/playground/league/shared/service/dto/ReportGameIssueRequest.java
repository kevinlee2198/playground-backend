package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.GameIssueConcernType;

public record ReportGameIssueRequest(Long gameId, GameIssueConcernType concernType, String note) {}
