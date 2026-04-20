package com.wilton.playground.league.shared.event;

/**
 * Published when {@code GameIssueReportService.reportGameIssue} accepts a report. Notification
 * fan-out to owning-aggregate admins + game scorekeeper lands in PR 11.
 */
public record GameIssueReportedEvent(Long gameId, Long reporterUserId, String concernType, String note) {}
