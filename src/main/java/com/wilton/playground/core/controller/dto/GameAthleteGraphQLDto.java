package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.service.dto.GivenAnswer;

/**
 * {@code givenAnswer} is as it is stored: the schema does not have it, and {@code GameAnswerService.findKnownAnswers}
 * says whether the viewer may know it.
 */
public record GameAthleteGraphQLDto(
        Long id,
        Long personId,
        String typedName,
        Long accountId,
        Long broughtById,
        Long invitedById,
        GivenAnswer givenAnswer) {

    public static GameAthleteGraphQLDto of(GameAthlete athlete) {
        Long accountId = athlete.getPerson().getUserId();
        Long sideId = athlete.getSide() == null ? null : athlete.getSide().getId();
        return new GameAthleteGraphQLDto(
                athlete.getId(),
                athlete.getPerson().getId(),
                athlete.getPerson().getName(),
                accountId,
                athlete.getBroughtById(),
                athlete.getInvitedById(),
                new GivenAnswer(athlete.getId(), athlete.getGame().getId(), sideId, accountId, athlete.getAnswer()));
    }
}
