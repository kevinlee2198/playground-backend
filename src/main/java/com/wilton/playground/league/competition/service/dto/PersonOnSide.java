package com.wilton.playground.league.competition.service.dto;

public record PersonOnSide(Long sideId, Long userId, Long personId) {

    public PersonOnSide {
        personId = userId == null ? personId : null;
    }
}
