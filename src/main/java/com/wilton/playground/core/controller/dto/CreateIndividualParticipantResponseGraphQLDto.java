package com.wilton.playground.core.controller.dto;

public class CreateIndividualParticipantResponseGraphQLDto {
    private IndividualParticipantGraphQLDto individualParticipant;

    public IndividualParticipantGraphQLDto getIndividualParticipant() {
        return individualParticipant;
    }

    public void setIndividualParticipant(IndividualParticipantGraphQLDto individualParticipant) {
        this.individualParticipant = individualParticipant;
    }
}
