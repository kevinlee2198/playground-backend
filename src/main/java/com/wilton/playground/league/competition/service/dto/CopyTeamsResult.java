package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import java.util.List;

/**
 * Sealed result of {@code copyTeamsFromPreviousSeason}. {@code Planned} is returned when the
 * request has {@code dryRun = true} — no writes happen. {@code Applied} is returned when the
 * copy actually runs, carrying the newly-created teams so the caller can project them back.
 */
public sealed interface CopyTeamsResult {

    record Planned(List<Preview> previews) implements CopyTeamsResult {}

    record Applied(List<LeagueTeam> createdTeams) implements CopyTeamsResult {}

    /**
     * One preview entry per source team that would be copied. {@code rosterPlayerIds} echoes the
     * active roster on the source team — the same player ids will be used for the target team's
     * roster (players are league-scoped, not season-scoped).
     */
    record Preview(Long sourceTeamId, String name, String color, Long captainUserId, List<Long> rosterPlayerIds) {}
}
