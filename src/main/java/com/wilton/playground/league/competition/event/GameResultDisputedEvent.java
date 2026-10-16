package com.wilton.playground.league.competition.event;

/**
 * Emitted after a participant disputes a reported result. The {@code GameResult} row is
 * hard-deleted as part of dispute, so listeners receive only IDs and the optional note — they
 * cannot re-fetch the row. No v1 consumer: requirements §8 defines no dispute notification.
 */
public record GameResultDisputedEvent(Long gameId, Long leagueId, Long disputedById, String note) {}
