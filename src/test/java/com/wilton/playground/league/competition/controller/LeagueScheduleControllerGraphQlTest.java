package com.wilton.playground.league.competition.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.TeamInstanceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.BatchCapExceededException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvalidScheduleInputException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(LeagueScheduleController.class)
class LeagueScheduleControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long LEAGUE_ID = 100L;
    private static final Long SEASON_ID = 10L;
    private static final Long HOME_TEAM_ID = 50L;
    private static final Long AWAY_TEAM_ID = 51L;
    private static final Long GAME_ID = 200L;
    private static final Long GAME_2_ID = 201L;
    private static final Long TEAM_INSTANCE_ID = 300L;

    @MockitoBean
    private LeagueScheduleService scheduleService;

    @MockitoBean
    private ConversionService conversionService;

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

    private TeamInstanceGraphQLDto buildTeamInstanceDto(Long id) {
        TeamInstanceGraphQLDto dto = new TeamInstanceGraphQLDto();
        dto.setId(id);
        return dto;
    }

    private TeamInstance buildTeamInstance(Long id) {
        TeamInstance ti = new TeamInstance();
        ti.setId(id);
        ti.setGame(buildGame(GAME_ID));
        return ti;
    }

    private void stubGameConverter(Long gameId) {
        when(conversionService.convert(any(Game.class), eq(GameGraphQLDto.class)))
                .thenAnswer(a -> buildGameDto(((Game) a.getArgument(0)).getId()));
    }

    private void stubTeamInstanceConverter(Long tiId) {
        when(conversionService.convert(any(TeamInstance.class), eq(TeamInstanceGraphQLDto.class)))
                .thenAnswer(a -> buildTeamInstanceDto(((TeamInstance) a.getArgument(0)).getId()));
    }

    private void stubCreateRequestConverter() {
        when(conversionService.convert(any(), eq(CreateScheduledGameRequest.class)))
                .thenAnswer(a -> new CreateScheduledGameRequest(
                        LEAGUE_ID, SEASON_ID, HOME_TEAM_ID, AWAY_TEAM_ID, LocalDateTime.now(), null, null, null));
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
                            leagueId: "100", homeTeamId: "50", awayTeamId: "51",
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
    void createScheduledGame_leagueNotFound_returnsLeagueNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        when(scheduleService.createScheduledGame(any(CreateScheduledGameRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueNotFoundException(LEAGUE_ID));

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGame(input: {
                            leagueId: "100", homeTeamId: "50", awayTeamId: "51",
                            localStart: "2026-05-01T18:00"
                          }) {
                            __typename
                            ... on LeagueNotFoundError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .isEqualTo("LeagueNotFoundError")
                .path("createScheduledGame.leagueId")
                .entity(String.class)
                .isEqualTo("100");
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
                            leagueId: "100", homeTeamId: "50", awayTeamId: "51",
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
                            leagueId: "100", seasonId: "10", homeTeamId: "50", awayTeamId: "51",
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
                            leagueId: "100", homeTeamId: "50", awayTeamId: "51",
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
                            leagueId: "100", homeTeamId: "50", awayTeamId: "51",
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
                            leagueId: "100", homeTeamId: "50", awayTeamId: "51",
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
                            leagueId: "100", homeTeamId: "50", awayTeamId: "51",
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

    @Test
    void createScheduledGames_batchCapExceeded_returnsBatchCapExceededError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        when(scheduleService.createScheduledGames(any(), any(PlaygroundPrincipal.class)))
                .thenThrow(new BatchCapExceededException(0, 50));

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGames(input: { games: [] }) {
                            __typename
                            ... on BatchCapExceededError { message submittedCount maxCount }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGames.__typename")
                .entity(String.class)
                .isEqualTo("BatchCapExceededError")
                .path("createScheduledGames.submittedCount")
                .entity(Integer.class)
                .isEqualTo(0)
                .path("createScheduledGames.maxCount")
                .entity(Integer.class)
                .isEqualTo(50);
    }

    @Test
    void createScheduledGames_mixedSuccessAndFailure_returnsRowResultsWithTypedVariants() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        stubGameConverter(GAME_ID);
        Game game1 = buildGame(GAME_ID);
        Game game2 = buildGame(GAME_2_ID);
        CreateScheduledGamesServiceResult serviceResult = new CreateScheduledGamesServiceResult(List.of(
                new CreateScheduledGamesServiceResult.Item.Success(0, game1),
                new CreateScheduledGamesServiceResult.Item.Failure(1, new InvalidScheduleInputException("bad row")),
                new CreateScheduledGamesServiceResult.Item.Success(2, game2)));
        when(scheduleService.createScheduledGames(any(), any(PlaygroundPrincipal.class)))
                .thenReturn(serviceResult);

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGames(input: { games: [
                            { leagueId: "100", homeTeamId: "50", awayTeamId: "51", localStart: "2026-05-01T18:00" },
                            { leagueId: "100", homeTeamId: "50", awayTeamId: "51", localStart: "2026-05-02T18:00" },
                            { leagueId: "100", homeTeamId: "50", awayTeamId: "51", localStart: "2026-05-03T18:00" }
                          ] }) {
                            __typename
                            ... on CreateScheduledGamesBatchResponse {
                              results {
                                rowIndex
                                result { __typename }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGames.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGamesBatchResponse")
                .path("createScheduledGames.results[0].result.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGameResponse")
                .path("createScheduledGames.results[1].result.__typename")
                .entity(String.class)
                .isEqualTo("InvalidScheduleInputError")
                .path("createScheduledGames.results[2].result.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGameResponse");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void createScheduledGames_unexpectedRowFailures_returnFixedMessage_notTheExceptionText(CapturedOutput output) {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        stubGameConverter(GAME_ID);
        CreateScheduledGamesServiceResult serviceResult = new CreateScheduledGamesServiceResult(List.of(
                new CreateScheduledGamesServiceResult.Item.Success(0, buildGame(GAME_ID)),
                new CreateScheduledGamesServiceResult.Item.Failure(
                        1,
                        new DataIntegrityViolationException("could not execute statement [ERROR: duplicate key value"
                                + " violates unique constraint \"game_share_token_uidx\" Detail: Key (share_token)=(SECRET-MARKER)"
                                + " already exists.] [insert into game (share_token,sport_type) values (?,?)]")),
                new CreateScheduledGamesServiceResult.Item.Failure(2, new NullPointerException())));
        when(scheduleService.createScheduledGames(any(), any(PlaygroundPrincipal.class)))
                .thenReturn(serviceResult);

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGames(input: { games: [
                            { leagueId: "100", homeTeamId: "50", awayTeamId: "51", localStart: "2026-05-01T18:00" },
                            { leagueId: "100", homeTeamId: "50", awayTeamId: "51", localStart: "2026-05-02T18:00" },
                            { leagueId: "100", homeTeamId: "50", awayTeamId: "51", localStart: "2026-05-03T18:00" }
                          ] }) {
                            ... on CreateScheduledGamesBatchResponse {
                              results { rowIndex result { __typename ... on Error { message } } }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGames.results[0].result.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGameResponse")
                .path("createScheduledGames.results[1].result.__typename")
                .entity(String.class)
                .isEqualTo("InvalidScheduleInputError")
                .path("createScheduledGames.results[1].result.message")
                .entity(String.class)
                .isEqualTo("This game could not be scheduled. Try again.")
                .path("createScheduledGames.results[2].result.__typename")
                .entity(String.class)
                .isEqualTo("InvalidScheduleInputError")
                .path("createScheduledGames.results[2].result.message")
                .entity(String.class)
                .isEqualTo("This game could not be scheduled. Try again.");
        assertThat(output.getAll())
                .contains(
                        "Failure at Mutation.createScheduledGames",
                        DataIntegrityViolationException.class.getName(),
                        NullPointerException.class.getName())
                .doesNotContain("SECRET-MARKER");
    }

    @Test
    void createScheduledGames_happyPath_allSuccess_returnsAllCreateScheduledGameResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubCreateRequestConverter();
        stubGameConverter(GAME_ID);
        Game game1 = buildGame(GAME_ID);
        Game game2 = buildGame(GAME_2_ID);
        CreateScheduledGamesServiceResult serviceResult = new CreateScheduledGamesServiceResult(List.of(
                new CreateScheduledGamesServiceResult.Item.Success(0, game1),
                new CreateScheduledGamesServiceResult.Item.Success(1, game2)));
        when(scheduleService.createScheduledGames(any(), any(PlaygroundPrincipal.class)))
                .thenReturn(serviceResult);

        graphQlTester
                .document("""
                        mutation {
                          createScheduledGames(input: { games: [
                            { leagueId: "100", homeTeamId: "50", awayTeamId: "51", localStart: "2026-05-01T18:00" },
                            { leagueId: "100", homeTeamId: "50", awayTeamId: "51", localStart: "2026-05-02T18:00" }
                          ] }) {
                            __typename
                            ... on CreateScheduledGamesBatchResponse {
                              results { rowIndex result { __typename } }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createScheduledGames.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGamesBatchResponse")
                .path("createScheduledGames.results[0].result.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGameResponse")
                .path("createScheduledGames.results[1].result.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGameResponse");
    }

    @Test
    void rescheduleGame_happyPath_returnsRescheduleGameResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubGameConverter(GAME_ID);
        when(scheduleService.rescheduleGame(eq(GAME_ID), any(LocalDateTime.class), any(PlaygroundPrincipal.class)))
                .thenReturn(buildGame(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          rescheduleGame(input: { gameId: "200", newLocalStart: "2026-06-01T18:00" }) {
                            __typename
                            ... on RescheduleGameResponse { game { id } }
                          }
                        }
                        """)
                .execute()
                .path("rescheduleGame.__typename")
                .entity(String.class)
                .isEqualTo("RescheduleGameResponse")
                .path("rescheduleGame.game.id")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void rescheduleGame_gameNotFound_returnsGameNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.rescheduleGame(eq(GAME_ID), any(LocalDateTime.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameNotFoundException());

        graphQlTester
                .document("""
                        mutation {
                          rescheduleGame(input: { gameId: "200", newLocalStart: "2026-06-01T18:00" }) {
                            __typename
                            ... on GameNotFoundError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("rescheduleGame.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("rescheduleGame.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void rescheduleGame_invalidStatusTransition_returnsInvalidGameStatusTransitionError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.rescheduleGame(eq(GAME_ID), any(LocalDateTime.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new InvalidGameStatusTransitionException(GameStatus.COMPLETE));

        graphQlTester
                .document("""
                        mutation {
                          rescheduleGame(input: { gameId: "200", newLocalStart: "2026-06-01T18:00" }) {
                            __typename
                            ... on InvalidGameStatusTransitionError { message }
                          }
                        }
                        """)
                .execute()
                .path("rescheduleGame.__typename")
                .entity(String.class)
                .isEqualTo("InvalidGameStatusTransitionError");
    }

    @Test
    void rescheduleGame_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.rescheduleGame(eq(GAME_ID), any(LocalDateTime.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(7L));

        graphQlTester
                .document("""
                        mutation {
                          rescheduleGame(input: { gameId: "200", newLocalStart: "2026-06-01T18:00" }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("rescheduleGame.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("rescheduleGame.leagueId")
                .entity(String.class)
                .isEqualTo("7")
                .path("rescheduleGame.message")
                .entity(String.class)
                .isEqualTo("League 7 is archived");
    }

    @Test
    void forfeitGame_happyPath_returnsForfeitGameResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubGameConverter(GAME_ID);
        when(scheduleService.forfeitGame(eq(GAME_ID), eq(TEAM_INSTANCE_ID), any(PlaygroundPrincipal.class)))
                .thenReturn(buildGame(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          forfeitGame(input: { gameId: "200", winnerTeamInstanceId: "300" }) {
                            __typename
                            ... on ForfeitGameResponse { game { id } }
                          }
                        }
                        """)
                .execute()
                .path("forfeitGame.__typename")
                .entity(String.class)
                .isEqualTo("ForfeitGameResponse")
                .path("forfeitGame.game.id")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void forfeitGame_gameNotFound_returnsGameNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.forfeitGame(eq(GAME_ID), eq(TEAM_INSTANCE_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameNotFoundException());

        graphQlTester
                .document("""
                        mutation {
                          forfeitGame(input: { gameId: "200", winnerTeamInstanceId: "300" }) {
                            __typename
                            ... on GameNotFoundError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("forfeitGame.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("forfeitGame.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void forfeitGame_teamInstanceNotFound_returnsTeamInstanceNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.forfeitGame(eq(GAME_ID), eq(TEAM_INSTANCE_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new TeamInstanceNotFoundException(TEAM_INSTANCE_ID));

        graphQlTester
                .document("""
                        mutation {
                          forfeitGame(input: { gameId: "200", winnerTeamInstanceId: "300" }) {
                            __typename
                            ... on TeamInstanceNotFoundError { message teamInstanceId }
                          }
                        }
                        """)
                .execute()
                .path("forfeitGame.__typename")
                .entity(String.class)
                .isEqualTo("TeamInstanceNotFoundError")
                .path("forfeitGame.teamInstanceId")
                .entity(String.class)
                .isEqualTo("300");
    }

    @Test
    void forfeitGame_invalidStatusTransition_returnsInvalidGameStatusTransitionError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.forfeitGame(eq(GAME_ID), eq(TEAM_INSTANCE_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new InvalidGameStatusTransitionException(GameStatus.FORFEITED));

        graphQlTester
                .document("""
                        mutation {
                          forfeitGame(input: { gameId: "200", winnerTeamInstanceId: "300" }) {
                            __typename
                            ... on InvalidGameStatusTransitionError { message currentStatus }
                          }
                        }
                        """)
                .execute()
                .path("forfeitGame.__typename")
                .entity(String.class)
                .isEqualTo("InvalidGameStatusTransitionError")
                .path("forfeitGame.currentStatus")
                .entity(String.class)
                .isEqualTo("FORFEITED");
    }

    @Test
    void forfeitGame_invalidScheduleInput_returnsInvalidGameStatusTransitionError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.forfeitGame(eq(GAME_ID), eq(TEAM_INSTANCE_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new InvalidScheduleInputException("TI not in game"));

        graphQlTester
                .document("""
                        mutation {
                          forfeitGame(input: { gameId: "200", winnerTeamInstanceId: "300" }) {
                            __typename
                            ... on InvalidGameStatusTransitionError { message }
                          }
                        }
                        """)
                .execute()
                .path("forfeitGame.__typename")
                .entity(String.class)
                .isEqualTo("InvalidGameStatusTransitionError");
    }

    @Test
    void forfeitGame_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.forfeitGame(eq(GAME_ID), eq(TEAM_INSTANCE_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(7L));

        graphQlTester
                .document("""
                        mutation {
                          forfeitGame(input: { gameId: "200", winnerTeamInstanceId: "300" }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("forfeitGame.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("forfeitGame.leagueId")
                .entity(String.class)
                .isEqualTo("7")
                .path("forfeitGame.message")
                .entity(String.class)
                .isEqualTo("League 7 is archived");
    }

    @Test
    void refreshTeamInstanceFromTeam_happyPath_returnsRefreshTeamInstanceResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubTeamInstanceConverter(TEAM_INSTANCE_ID);
        when(scheduleService.refreshTeamInstanceFromTeam(eq(TEAM_INSTANCE_ID), any(PlaygroundPrincipal.class)))
                .thenReturn(buildTeamInstance(TEAM_INSTANCE_ID));

        graphQlTester
                .document("""
                        mutation {
                          refreshTeamInstanceFromTeam(input: { teamInstanceId: "300" }) {
                            __typename
                            ... on RefreshTeamInstanceResponse { teamInstance { id } }
                          }
                        }
                        """)
                .execute()
                .path("refreshTeamInstanceFromTeam.__typename")
                .entity(String.class)
                .isEqualTo("RefreshTeamInstanceResponse")
                .path("refreshTeamInstanceFromTeam.teamInstance.id")
                .entity(String.class)
                .isEqualTo("300");
    }

    @Test
    void refreshTeamInstanceFromTeam_tiNotFound_returnsTeamInstanceNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.refreshTeamInstanceFromTeam(eq(TEAM_INSTANCE_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new TeamInstanceNotFoundException(TEAM_INSTANCE_ID));

        graphQlTester
                .document("""
                        mutation {
                          refreshTeamInstanceFromTeam(input: { teamInstanceId: "300" }) {
                            __typename
                            ... on TeamInstanceNotFoundError { message teamInstanceId }
                          }
                        }
                        """)
                .execute()
                .path("refreshTeamInstanceFromTeam.__typename")
                .entity(String.class)
                .isEqualTo("TeamInstanceNotFoundError")
                .path("refreshTeamInstanceFromTeam.teamInstanceId")
                .entity(String.class)
                .isEqualTo("300");
    }

    @Test
    void refreshTeamInstanceFromTeam_leagueTeamNotFound_returnsLeagueTeamNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.refreshTeamInstanceFromTeam(eq(TEAM_INSTANCE_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueTeamNotFoundException(HOME_TEAM_ID));

        graphQlTester
                .document("""
                        mutation {
                          refreshTeamInstanceFromTeam(input: { teamInstanceId: "300" }) {
                            __typename
                            ... on LeagueTeamNotFoundError { message teamId }
                          }
                        }
                        """)
                .execute()
                .path("refreshTeamInstanceFromTeam.__typename")
                .entity(String.class)
                .isEqualTo("LeagueTeamNotFoundError")
                .path("refreshTeamInstanceFromTeam.teamId")
                .entity(String.class)
                .isEqualTo("50");
    }

    @Test
    void refreshTeamInstanceFromTeam_invalidScheduleInput_returnsTeamInstanceNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.refreshTeamInstanceFromTeam(eq(TEAM_INSTANCE_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new InvalidScheduleInputException("TI not linked to any team"));

        graphQlTester
                .document("""
                        mutation {
                          refreshTeamInstanceFromTeam(input: { teamInstanceId: "300" }) {
                            __typename
                            ... on TeamInstanceNotFoundError { message teamInstanceId }
                          }
                        }
                        """)
                .execute()
                .path("refreshTeamInstanceFromTeam.__typename")
                .entity(String.class)
                .isEqualTo("TeamInstanceNotFoundError")
                .path("refreshTeamInstanceFromTeam.teamInstanceId")
                .entity(String.class)
                .isEqualTo("300");
    }

    @Test
    void refreshTeamInstanceFromTeam_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(scheduleService.refreshTeamInstanceFromTeam(eq(TEAM_INSTANCE_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(7L));

        graphQlTester
                .document("""
                        mutation {
                          refreshTeamInstanceFromTeam(input: { teamInstanceId: "300" }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("refreshTeamInstanceFromTeam.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("refreshTeamInstanceFromTeam.leagueId")
                .entity(String.class)
                .isEqualTo("7")
                .path("refreshTeamInstanceFromTeam.message")
                .entity(String.class)
                .isEqualTo("League 7 is archived");
    }
}
