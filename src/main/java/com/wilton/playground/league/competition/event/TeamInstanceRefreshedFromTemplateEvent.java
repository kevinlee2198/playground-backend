package com.wilton.playground.league.competition.event;

/**
 * Emitted when {@code LeagueScheduleService.refreshTeamInstanceFromTeam} re-copies the current
 * {@code LeagueTeam} name / color / roster onto a {@code TeamInstance}. Administrative; no
 * notification fan-out planned.
 */
public record TeamInstanceRefreshedFromTemplateEvent(
        Long teamInstanceId, Long sourceTeamId, Long gameId, Long refreshedById) {}
