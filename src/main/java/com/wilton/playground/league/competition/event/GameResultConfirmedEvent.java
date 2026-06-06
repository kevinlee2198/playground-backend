package com.wilton.playground.league.competition.event;

/**
 * Emitted after a game result is confirmed. PR 11's notification listener fans out to all game
 * participants and league admins, deduped (notification #17).
 */
public record GameResultConfirmedEvent(Long gameId, Long gameResultId, Long leagueId, Long confirmedById) {}
