package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.GameIssueConcernType;

public record GameIssueReportedEvent(
        Long gameId, Long leagueId, Long groupId, Long reporterUserId, GameIssueConcernType concernType, String note) {}
