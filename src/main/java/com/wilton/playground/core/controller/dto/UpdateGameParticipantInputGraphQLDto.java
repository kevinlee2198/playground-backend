package com.wilton.playground.core.controller.dto;

import jakarta.validation.Valid;

public record UpdateGameParticipantInputGraphQLDto(
        @Valid UpdateTeamInstanceInputGraphQLDto teamInstance, UpdateIndividualParticipantInputGraphQLDto individual) {}
