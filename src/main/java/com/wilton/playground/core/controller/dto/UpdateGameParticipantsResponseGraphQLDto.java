package com.wilton.playground.core.controller.dto;

import java.util.List;

public class UpdateGameParticipantsResponseGraphQLDto {
    private List<GameParticipantGraphQLDto> participants;

    public List<GameParticipantGraphQLDto> getParticipants() {
        return participants;
    }

    public void setParticipants(List<GameParticipantGraphQLDto> participants) {
        this.participants = participants;
    }
}
