package com.wilton.playground.core.controller.dto;

public record UpdateGameParticipantInputGraphQLDto(
        UpdateTeamInstanceInputGraphQLDto teamInstance, UpdateIndividualParticipantInputGraphQLDto individual) {}
