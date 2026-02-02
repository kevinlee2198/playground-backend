package com.wilton.playground.core.controller.dto;

public record UpdateGameParticipantsInputGraphQLDto(
        UpdateTeamInstancesInputGraphQLDto teamInstances, UpdateIndividualParticipantsInputGraphQLDto individuals) {}
