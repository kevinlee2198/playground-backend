package com.wilton.playground.core.controller.dto;

import com.wilton.playground.user.controller.dto.PersonGraphQLDto;

public record GameAthleteGraphQLDto(Long id, PersonGraphQLDto person) {}
