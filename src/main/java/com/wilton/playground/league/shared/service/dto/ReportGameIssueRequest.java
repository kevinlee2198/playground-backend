package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.GameIssueConcernType;

/** Service-level request for {@code GameIssueReportService.reportGameIssue}. {@code note} is optional. */
public record ReportGameIssueRequest(Long gameId, GameIssueConcernType concernType, String note) {}
