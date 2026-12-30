package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;

/**
 * The person is as the viewer is shown them. {@code userId} and {@code givenAnswer} are as they are stored: the schema
 * has neither, and whoever fills a field from them decides whether the viewer may know.
 */
public record GameAthleteGraphQLDto(
        Long id, PersonGraphQLDto person, Long gameId, Long userId, GameAnswer givenAnswer) {}
