package com.wilton.playground.core.controller.dto;

import jakarta.validation.Valid;

public record UpdateGameParticipantsInputGraphQLDto(
        @Valid UpdateTeamInstancesInputGraphQLDto teamInstances,
        UpdateIndividualParticipantsInputGraphQLDto individuals) {}
