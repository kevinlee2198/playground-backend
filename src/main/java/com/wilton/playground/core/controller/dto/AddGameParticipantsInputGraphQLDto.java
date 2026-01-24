package com.wilton.playground.core.controller.dto;

public record AddGameParticipantsInputGraphQLDto(
        AddTeamInstancesInputGraphQLDto teamInstances, AddIndividualParticipantsInputGraphQLDto individuals) {}
