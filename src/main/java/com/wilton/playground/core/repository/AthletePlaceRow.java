package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameAnswer;

public record AthletePlaceRow(
        Long id, Long gameId, Long sideId, Long userId, GameAnswer answer, boolean plays, Long broughtByUserId) {

    public boolean playsOnASide() {
        return plays && sideId != null;
    }

    public boolean playsOn(Long otherSideId) {
        return plays && otherSideId.equals(sideId);
    }
}
