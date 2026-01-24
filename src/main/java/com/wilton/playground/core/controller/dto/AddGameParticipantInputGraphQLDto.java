package com.wilton.playground.core.controller.dto;

public record AddGameParticipantInputGraphQLDto(
        AddTeamInstanceInputGraphQLDto teamInstance, AddIndividualParticipantInputGraphQLDto individual) {}
