package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.GameIssueConcernType;
import java.util.UUID;

public record GameIssueReportedEvent(
        UUID eventId,
        Long gameId,
        Long leagueId,
        Long groupId,
        Long reporterUserId,
        GameIssueConcernType concernType,
        String note) {

    public GameIssueReportedEvent(
            Long gameId,
            Long leagueId,
            Long groupId,
            Long reporterUserId,
            GameIssueConcernType concernType,
            String note) {
        this(UUID.randomUUID(), gameId, leagueId, groupId, reporterUserId, concernType, note);
    }
}
