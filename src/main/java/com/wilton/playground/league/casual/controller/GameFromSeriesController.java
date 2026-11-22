package com.wilton.playground.league.casual.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.league.casual.controller.dto.CreateGameFromSeriesOccurrenceInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.CreateGameFromSeriesOccurrenceResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.error.GameSeriesEndedError;
import com.wilton.playground.league.casual.controller.dto.error.GameSeriesNotFoundError;
import com.wilton.playground.league.casual.controller.dto.error.GroupArchivedError;
import com.wilton.playground.league.casual.controller.dto.error.InvalidOccurrenceDateError;
import com.wilton.playground.league.casual.controller.dto.error.OccurrenceOutsideMaterializationWindowError;
import com.wilton.playground.league.casual.controller.dto.error.OccurrenceSkippedError;
import com.wilton.playground.league.casual.service.GameFromSeriesService;
import com.wilton.playground.league.casual.service.dto.MaterializationResult;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InvalidOccurrenceDateException;
import com.wilton.playground.league.exception.OccurrenceOutsideMaterializationWindowException;
import com.wilton.playground.league.exception.OccurrenceSkippedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GameFromSeriesController {

    private final GameFromSeriesService gameFromSeriesService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    public GameFromSeriesController(
            GameFromSeriesService gameFromSeriesService, GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameFromSeriesService = gameFromSeriesService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGameFromSeriesOccurrence(
            @Argument CreateGameFromSeriesOccurrenceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            MaterializationResult result = gameFromSeriesService.createGameFromSeriesOccurrence(
                    input.seriesId(), input.occurrenceDate(), principal);
            return new CreateGameFromSeriesOccurrenceResponseGraphQLDto(
                    gameGraphQLDtoFactory.create(result.game()), result.created());
        } catch (GameSeriesNotFoundException e) {
            return new GameSeriesNotFoundError(e.getMessage(), e.getSeriesId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), e.getGroupId());
        } catch (GameSeriesEndedException e) {
            return new GameSeriesEndedError(e.getMessage(), e.getSeriesId());
        } catch (OccurrenceOutsideMaterializationWindowException e) {
            return new OccurrenceOutsideMaterializationWindowError(
                    e.getMessage(), e.getSeriesId(), e.getOccurrenceDate(), e.getEarliest(), e.getLatest());
        } catch (OccurrenceSkippedException e) {
            return new OccurrenceSkippedError(e.getMessage(), e.getSeriesId(), e.getOccurrenceDate());
        } catch (InvalidOccurrenceDateException e) {
            return new InvalidOccurrenceDateError(e.getMessage(), e.getSeriesId(), e.getOccurrenceDate());
        }
    }
}
