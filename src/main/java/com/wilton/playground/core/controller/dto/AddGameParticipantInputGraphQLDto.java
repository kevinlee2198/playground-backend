package com.wilton.playground.core.controller.dto;

import jakarta.validation.Valid;

public record AddGameParticipantInputGraphQLDto(
        @Valid AddTeamInstanceInputGraphQLDto teamInstance, AddIndividualParticipantInputGraphQLDto individual) {}
