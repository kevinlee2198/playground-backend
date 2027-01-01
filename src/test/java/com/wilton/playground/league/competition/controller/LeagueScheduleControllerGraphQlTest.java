package com.wilton.playground.league.competition.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvalidScheduleInputException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(LeagueScheduleController.class)
class LeagueScheduleControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long LEAGUE_ID = 100L;
    private static final Long SEASON_ID = 10L;
    private static final Long HOME_TEAM_ID = 50L;
    private static final Long AWAY_TEAM_ID = 51L;
    private static final Long GAME_ID = 200L;

    @MockitoBean
    private LeagueScheduleService scheduleService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    private GameGraphQLDto buildGameDto(Long id) {
        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(id);
        return dto;
    }

    private Game buildGame(Long id) {
        Game game = new Game();
        game.setId(id);
        return game;
    }

    private void stubGameConverter(Long gameId) {
        when(gameGraphQLDtoFactory.create(any(Game.class)))
                .thenAnswer(a -> buildGameDto(((Game) a.getArgument(0)).getId()));
    }

    private void stubCreateRequestConverter() {
        when(conversionService.convert(any(), eq(CreateScheduledGameRequest.class)))
                .thenAnswer(a -> new CreateScheduledGameRequest(
                        SEASON_ID, HOME_TEAM_ID, AWAY_TEAM_ID, LocalDateTime.now(), null, null, null, null));
    }

    @Test
    void createScheduledGame_happyPath_returnsCreateScheduledGameResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        stubGameConverter(GAME_ID);
        when(scheduleService.createScheduledGame(any(CreateScheduledGameRequest.class), any(PlaygroundPrincipal.class)))
                .thenReturn(buildGame(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGame(input: {
                            seasonId: "10", homeTeamId: "50", awayTeamId: "51",
                            localStart: "2026-05-01T18:00"
                          }) {
                            __typename
                            ... on CreateScheduledGameResponse { game { id } }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGameResponse")
                .path("createScheduledGame.game.id")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void createScheduledGame_withoutASeason_isNotAValidRequest() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        stubGameConverter(GAME_ID);
        when(scheduleService.createScheduledGame(any(CreateScheduledGameRequest.class), any(PlaygroundPrincipal.class)))
                .thenReturn(buildGame(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGame(input: {
                            homeTeamId: "50", awayTeamId: "51", localStart: "2026-05-01T18:00"
                          }) { __typename }
                        }
                        """)
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .singleElement()
                        .satisfies(error -> assertThat(error.getMessage()).contains("seasonId")));

        verifyNoInteractions(scheduleService);
    }

    @Test
    void createScheduledGame_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        when(scheduleService.createScheduledGame(any(CreateScheduledGameRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(LEAGUE_ID));

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGame(input: {
                            seasonId: "10", homeTeamId: "50", awayTeamId: "51",
                            localStart: "2026-05-01T18:00"
                          }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("createScheduledGame.leagueId")
                .entity(String.class)
                .isEqualTo("100");
    }

    @Test
    void createScheduledGame_seasonNotFound_returnsSeasonNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        when(scheduleService.createScheduledGame(any(CreateScheduledGameRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new SeasonNotFoundException(SEASON_ID));

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGame(input: {
                            seasonId: "10", homeTeamId: "50", awayTeamId: "51",
                            localStart: "2026-05-01T18:00"
                          }) {
                            __typename
                            ... on SeasonNotFoundError { message seasonId }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .isEqualTo("SeasonNotFoundError")
                .path("createScheduledGame.seasonId")
                .entity(String.class)
                .isEqualTo("10");
    }

    @Test
    void createScheduledGame_leagueTeamNotFound_returnsLeagueTeamNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        when(scheduleService.createScheduledGame(any(CreateScheduledGameRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueTeamNotFoundException(HOME_TEAM_ID));

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGame(input: {
                            seasonId: "10", homeTeamId: "50", awayTeamId: "51",
                            localStart: "2026-05-01T18:00"
                          }) {
                            __typename
                            ... on LeagueTeamNotFoundError { message teamId }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .isEqualTo("LeagueTeamNotFoundError")
                .path("createScheduledGame.teamId")
                .entity(String.class)
                .isEqualTo("50");
    }

    @Test
    void createScheduledGame_archivedLeagueTeam_returnsArchivedLeagueTeamError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        when(scheduleService.createScheduledGame(any(CreateScheduledGameRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new ArchivedLeagueTeamException(HOME_TEAM_ID));

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGame(input: {
                            seasonId: "10", homeTeamId: "50", awayTeamId: "51",
                            localStart: "2026-05-01T18:00"
                          }) {
                            __typename
                            ... on ArchivedLeagueTeamError { message teamId }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .isEqualTo("ArchivedLeagueTeamError")
                .path("createScheduledGame.teamId")
                .entity(String.class)
                .isEqualTo("50");
    }

    @Test
    void createScheduledGame_invalidScheduleInput_returnsInvalidScheduleInputError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        when(scheduleService.createScheduledGame(any(CreateScheduledGameRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new InvalidScheduleInputException("home/away same"));

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGame(input: {
                            seasonId: "10", homeTeamId: "50", awayTeamId: "51",
                            localStart: "2026-05-01T18:00"
                          }) {
                            __typename
                            ... on InvalidScheduleInputError { message }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .isEqualTo("InvalidScheduleInputError");
    }

    @Test
    void createScheduledGame_insufficientRole_returnsInsufficientLeagueRoleError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        when(scheduleService.createScheduledGame(any(CreateScheduledGameRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new InsufficientLeagueRoleException(LEAGUE_ID, "ADMIN"));

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGame(input: {
                            seasonId: "10", homeTeamId: "50", awayTeamId: "51",
                            localStart: "2026-05-01T18:00"
                          }) {
                            __typename
                            ... on InsufficientLeagueRoleError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError")
                .path("createScheduledGame.leagueId")
                .entity(String.class)
                .isEqualTo("100");
    }
}
