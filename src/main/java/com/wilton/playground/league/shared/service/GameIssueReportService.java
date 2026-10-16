package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;

/** Game-issue reports. A report is not persisted — it is delivered as notification #15. */
public interface GameIssueReportService {

    /**
     * Report an issue with a game the caller can read. The read check runs first, so a missing or
     * unreadable game fails without consuming the caller's rate-limit budget. Rate-limited at 3 reports
     * per 24h per reporter (design §13). Publishes {@code GameIssueReportedEvent}.
     *
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException when the game does not exist
     * @throws org.springframework.security.access.AccessDeniedException when the caller cannot read the game
     * @throws com.wilton.playground.league.exception.RateLimitException when the reporter's budget is spent
     */
    void reportGameIssue(ReportGameIssueRequest request, PlaygroundPrincipal principal);
}
