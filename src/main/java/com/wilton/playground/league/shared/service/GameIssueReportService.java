package com.wilton.playground.league.shared.service;

import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;

/**
 * Game-issue report service. In PR 4 this is a rate-limited event publisher — notification
 * fan-out lands in PR 11 via {@code GameIssueReportedEvent}.
 */
public interface GameIssueReportService {

    /**
     * Record a game-issue report. Rate-limited at 3 reports per 24h per reporter (design §13).
     * Publishes a {@code GameIssueReportedEvent} for notification fan-out (PR 11).
     */
    void reportGameIssue(ReportGameIssueRequest request, Long reporterId);
}
