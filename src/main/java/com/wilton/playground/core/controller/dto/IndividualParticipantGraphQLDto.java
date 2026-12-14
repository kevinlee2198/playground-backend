package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.shared.SportType;

public class IndividualParticipantGraphQLDto implements GameParticipantGraphQLDto {
    private Long id;
    private Long gameId;
    private Long userId;
    private Long guestParticipantId;
    private SportType sportType;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getGuestParticipantId() {
        return guestParticipantId;
    }

    public void setGuestParticipantId(Long guestParticipantId) {
        this.guestParticipantId = guestParticipantId;
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }
}
