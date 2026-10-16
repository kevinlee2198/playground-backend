package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.GameIssueConcernType;

/**
 * Published when {@code GameIssueReportService.reportGameIssue} accepts a report. Drives notification
 * #15 {@code GAME_ISSUE_REPORTED} to the owning aggregate's admins plus the game's OWNER / EDITOR
 * members. At most one of {@code leagueId} / {@code groupId} is set (both null for a standalone game,
 * in which case only the game's members are notified).
 */
public record GameIssueReportedEvent(
        Long gameId, Long leagueId, Long groupId, Long reporterUserId, GameIssueConcernType concernType, String note) {}
