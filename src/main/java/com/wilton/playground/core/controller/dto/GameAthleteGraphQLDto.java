package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.service.dto.GivenAnswer;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;

/**
 * The person is as the viewer is shown them. {@code givenAnswer} is as it is stored: the schema does not have it, and
 * {@code GameAnswerService.findKnownAnswers} says whether the viewer may know it.
 */
public record GameAthleteGraphQLDto(Long id, PersonGraphQLDto person, GivenAnswer givenAnswer) {}
