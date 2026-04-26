package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.league.competition.domain.LeagueTeam;

/**
 * Distinguishes the two possible outcomes of {@code deleteLeagueTeam}: either the team had no
 * {@code TeamInstance.sourceTeamId} references and was hard-deleted, or it had references and
 * was soft-archived (row retained so game snapshots still resolve).
 */
public sealed interface DeleteLeagueTeamResult {

    record HardDeleted(Long teamId) implements DeleteLeagueTeamResult {}

    record Archived(LeagueTeam team) implements DeleteLeagueTeamResult {}
}
