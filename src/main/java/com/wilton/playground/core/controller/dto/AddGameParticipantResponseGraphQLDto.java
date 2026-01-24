package com.wilton.playground.core.controller.dto;

public class AddGameParticipantResponseGraphQLDto {
    private GameParticipantGraphQLDto participant;

    public GameParticipantGraphQLDto getParticipant() {
        return participant;
    }

    public void setParticipant(GameParticipantGraphQLDto participant) {
        this.participant = participant;
    }
}
