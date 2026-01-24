package com.wilton.playground.core.controller.dto;

public record RemoveGameParticipantsInputGraphQLDto(
        RemoveTeamInstancesInputGraphQLDto teamInstances, RemoveIndividualParticipantsInputGraphQLDto individuals) {}
