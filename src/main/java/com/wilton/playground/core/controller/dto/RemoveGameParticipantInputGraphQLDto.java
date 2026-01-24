package com.wilton.playground.core.controller.dto;

public record RemoveGameParticipantInputGraphQLDto(
        RemoveTeamInstanceInputGraphQLDto teamInstance, RemoveIndividualParticipantInputGraphQLDto individual) {}
