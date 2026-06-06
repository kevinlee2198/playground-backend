package com.wilton.playground.league.competition.event;

/**
 * Emitted after a participant disputes a reported result. The {@code GameResult} row is
 * hard-deleted as part of dispute, so listeners receive only IDs and the optional note — they
 * cannot re-fetch the row. PR 11 fans out to the original reporter and league admins.
 */
public record GameResultDisputedEvent(Long gameId, Long leagueId, Long disputedById, String note) {}
