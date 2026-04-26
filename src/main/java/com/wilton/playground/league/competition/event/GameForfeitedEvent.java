package com.wilton.playground.league.competition.event;

/**
 * Emitted after an admin forfeits a game. {@code winnerTeamInstanceId} is the team awarded the
 * win; the losing side is whichever other {@code TeamInstance} belongs to the same Game.
 * Notification listeners (PR 11) fan out to game participants and both team captains.
 */
public record GameForfeitedEvent(Long gameId, Long leagueId, Long winnerTeamInstanceId, Long forfeitedById) {}
