package com.wilton.playground.league.shared.service.dto;

/**
 * Service-level request for {@code GameIssueReportService.reportGameIssue}. The {@code
 * concernType} is held as a raw string at this layer — the enum is defined in the GraphQL schema
 * that lands alongside the mutation in PR 7.
 */
public record ReportGameIssueRequest(Long gameId, String concernType, String note) {}
