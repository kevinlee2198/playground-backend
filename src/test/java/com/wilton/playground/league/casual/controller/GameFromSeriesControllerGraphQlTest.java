package com.wilton.playground.league.casual.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.casual.service.GameFromSeriesService;
import com.wilton.playground.league.casual.service.dto.MaterializationResult;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InvalidOccurrenceDateException;
import com.wilton.playground.league.exception.OccurrenceOutsideMaterializationWindowException;
import com.wilton.playground.league.exception.OccurrenceSkippedException;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(GameFromSeriesController.class)
class GameFromSeriesControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long SERIES_ID = 300L;
    private static final LocalDate DATE = LocalDate.of(2026, 5, 11);

    private static final String MUTATION = """
            mutation {
              createGameFromSeriesOccurrence(input: { seriesId: 300, occurrenceDate: "2026-05-11" }) {
                __typename
                ... on CreateGameFromSeriesOccurrenceResponse { created game { id } }
                ... on GameSeriesNotFoundError { seriesId }
                ... on OccurrenceOutsideMaterializationWindowError { occurrenceDate earliest latest }
                ... on OccurrenceSkippedError { occurrenceDate }
                ... on InvalidOccurrenceDateError { occurrenceDate }
              }
            }
            """;

    @MockitoBean
    private GameFromSeriesService gameFromSeriesService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @BeforeEach
    void authenticate() {
        PlaygroundPrincipal principal = TestConstants.principal1();
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
    }

    private void stubThrows(RuntimeException e) {
        when(gameFromSeriesService.createGameFromSeriesOccurrence(eq(SERIES_ID), eq(DATE), any()))
                .thenThrow(e);
    }

    @Test
    void created_returnsGameAndCreatedTrue() {
        Game game = new Game();
        game.setId(900L);
        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(900L);
        when(gameFromSeriesService.createGameFromSeriesOccurrence(eq(SERIES_ID), eq(DATE), any()))
                .thenReturn(new MaterializationResult(game, true));
        when(gameGraphQLDtoFactory.create(game)).thenReturn(dto);

        graphQlTester
                .document(MUTATION)
                .execute()
                .path("createGameFromSeriesOccurrence.created")
                .entity(Boolean.class)
                .isEqualTo(true)
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .isEqualTo("900");
    }

    @Test
    void alreadyMaterialized_returnsCreatedFalse() {
        Game game = new Game();
        game.setId(900L);
        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(900L);
        when(gameFromSeriesService.createGameFromSeriesOccurrence(eq(SERIES_ID), eq(DATE), any()))
                .thenReturn(new MaterializationResult(game, false));
        when(gameGraphQLDtoFactory.create(game)).thenReturn(dto);

        graphQlTester
                .document(MUTATION)
                .execute()
                .path("createGameFromSeriesOccurrence.created")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    @Test
    void notFound() {
        stubThrows(new GameSeriesNotFoundException(SERIES_ID));

        graphQlTester
                .document(MUTATION)
                .execute()
                .path("createGameFromSeriesOccurrence.seriesId")
                .entity(String.class)
                .isEqualTo("300");
    }

    @Test
    void ended() {
        stubThrows(new GameSeriesEndedException(SERIES_ID));

        graphQlTester
                .document(MUTATION)
                .execute()
                .path("createGameFromSeriesOccurrence.__typename")
                .entity(String.class)
                .isEqualTo("GameSeriesEndedError");
    }

    @Test
    void createGameFromSeriesOccurrence_groupArchived_returnsGroupArchivedError() {
        stubThrows(new GroupArchivedException(99L));

        graphQlTester
                .document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: 300, occurrenceDate: "2026-05-11" }) {
                            __typename
                            ... on GroupArchivedError { groupId }
                          }
                        }
                        """)
                .execute()
                .path("createGameFromSeriesOccurrence.__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError")
                .path("createGameFromSeriesOccurrence.groupId")
                .entity(String.class)
                .isEqualTo("99");
    }

    @Test
    void outsideWindow_carriesTheWindowBounds() {
        stubThrows(new OccurrenceOutsideMaterializationWindowException(
                SERIES_ID, DATE, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 15)));

        graphQlTester
                .document(MUTATION)
                .execute()
                .path("createGameFromSeriesOccurrence.__typename")
                .entity(String.class)
                .isEqualTo("OccurrenceOutsideMaterializationWindowError")
                .path("createGameFromSeriesOccurrence.earliest")
                .entity(String.class)
                .isEqualTo("2026-04-01")
                .path("createGameFromSeriesOccurrence.latest")
                .entity(String.class)
                .isEqualTo("2026-04-15");
    }

    @Test
    void skipped() {
        stubThrows(new OccurrenceSkippedException(SERIES_ID, DATE));

        graphQlTester
                .document(MUTATION)
                .execute()
                .path("createGameFromSeriesOccurrence.__typename")
                .entity(String.class)
                .isEqualTo("OccurrenceSkippedError");
    }

    @Test
    void invalidOccurrence() {
        stubThrows(new InvalidOccurrenceDateException(SERIES_ID, DATE));

        graphQlTester
                .document(MUTATION)
                .execute()
                .path("createGameFromSeriesOccurrence.__typename")
                .entity(String.class)
                .isEqualTo("InvalidOccurrenceDateError")
                .path("createGameFromSeriesOccurrence.occurrenceDate")
                .entity(String.class)
                .isEqualTo("2026-05-11");
    }
}
