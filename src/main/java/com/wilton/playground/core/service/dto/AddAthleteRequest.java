package com.wilton.playground.core.service.dto;

import java.util.UUID;

/**
 * One more athlete for a game: the account {@code userId}, or a guest named {@code guestName} where that is null.
 *
 * @param sideId the team to join; null in a singles game, where the athlete gets a side of their own
 */
public record AddAthleteRequest(UUID requestId, Long gameId, Long sideId, Long userId, String guestName) {}
