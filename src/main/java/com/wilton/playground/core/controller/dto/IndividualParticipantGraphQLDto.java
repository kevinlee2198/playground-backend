package com.wilton.playground.core.controller.dto;

public class IndividualParticipantGraphQLDto implements GameParticipantGraphQLDto {
    private Long id;
    private Long playerId;
    private com.wilton.playground.common.core.SportType sportType;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getPlayerId() {
        return playerId;
    }

    public void setPlayerId(Long playerId) {
        this.playerId = playerId;
    }

    public com.wilton.playground.common.core.SportType getSportType() {
        return sportType;
    }

    public void setSportType(com.wilton.playground.common.core.SportType sportType) {
        this.sportType = sportType;
    }
}
