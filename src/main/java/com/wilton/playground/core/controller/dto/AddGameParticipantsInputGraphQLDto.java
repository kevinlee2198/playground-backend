package com.wilton.playground.core.controller.dto;

import jakarta.validation.Valid;

public record AddGameParticipantsInputGraphQLDto(
        @Valid AddTeamInstancesInputGraphQLDto teamInstances,
        @Valid AddIndividualParticipantsInputGraphQLDto individuals) {}
