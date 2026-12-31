package com.wilton.playground.league.competition.service.dto;

/** Somebody on a side of a game: by their account, or by {@code personId} when they have none. */
public record PersonOnSide(Long sideId, Long userId, Long personId) {

    public static PersonOnSide of(Long sideId, Long userId, Long personId) {
        return new PersonOnSide(sideId, userId, userId == null ? personId : null);
    }
}
