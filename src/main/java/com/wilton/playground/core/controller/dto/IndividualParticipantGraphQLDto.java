package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.shared.SportType;

public class IndividualParticipantGraphQLDto implements GameParticipantGraphQLDto {
    private Long id;
    private Long gameId;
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

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }
}
