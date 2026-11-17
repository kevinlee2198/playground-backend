package com.wilton.playground.league.competition.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.controller.dto.GameResultGraphQLDto;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.service.GameResultService;
import com.wilton.playground.league.competition.service.dto.ConfirmedGameResult;
import com.wilton.playground.league.competition.service.dto.ReportWithScoreInput;
import com.wilton.playground.league.exception.GameNotReportableException;
import com.wilton.playground.league.exception.GameResultAlreadyConfirmedException;
import com.wilton.playground.league.exception.GameResultNotConfirmedException;
import com.wilton.playground.league.exception.GameResultNotReportedException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.exception.ScoreErrorCode;
import com.wilton.playground.league.exception.ScoreNotEnteredException;
import com.wilton.playground.league.exception.ScoreValidationException;
import com.wilton.playground.league.exception.SelfConfirmBlockedException;
import com.wilton.playground.league.exception.TeamScoreException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(GameResultController.class)
class GameResultControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GAME_ID = 200L;
    private static final Long LEAGUE_ID = 100L;
    private static final Long TEAM_INSTANCE_ID = 300L;
    private static final Long USER_ID = 1L;

    @MockitoBean
    private GameResultService gameResultService;

    @MockitoBean
    private ConversionService conversionService;

    private GameResult buildGameResult(Long id) {
        GameResult result = new GameResult();
        result.setId(id);
        result.setReportedById(USER_ID);
        result.setReportedAt(Instant.parse("2026-05-01T18:00:00Z"));
        return result;
    }

    private GameResultGraphQLDto buildGameResultDto(Long id) {
        return new GameResultGraphQLDto(id, USER_ID, Instant.parse("2026-05-01T18:00:00Z"), null, null, null);
    }

    private void stubResultConverter(Long gameId) {
        when(conversionService.convert(any(GameResult.class), eq(GameResultGraphQLDto.class)))
                .thenAnswer(a -> buildGameResultDto(((GameResult) a.getArgument(0)).getId()));
    }

    private void stubScoresConverter() {
        when(conversionService.convert(any(), eq(ReportWithScoreInput.class)))
                .thenReturn(new ReportWithScoreInput.Basketball(
                        List.of(new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_ID, 90))));
    }

    // =========================================================================
    // reportGameResult
    // =========================================================================

    @Test
    void reportGameResult_happyPath_returnsReportGameResultResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubResultConverter(GAME_ID);
        when(gameResultService.report(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenReturn(buildGameResult(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on ReportGameResultResponse { result { id } }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse")
                .path("reportGameResult.result.id")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameResult_gameNotFound_returnsGameNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.report(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameNotFoundException(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on GameNotFoundError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("reportGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameResult_scoreNotEntered_returnsScoreNotEnteredError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.report(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new ScoreNotEnteredException(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on ScoreNotEnteredError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ScoreNotEnteredError")
                .path("reportGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameResult_alreadyConfirmed_returnsGameResultAlreadyConfirmedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.report(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameResultAlreadyConfirmedException(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on GameResultAlreadyConfirmedError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameResultAlreadyConfirmedError")
                .path("reportGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameResult_insufficientRole_returnsInsufficientLeagueRoleError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.report(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new InsufficientLeagueRoleException(LEAGUE_ID, "MEMBER"));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on InsufficientLeagueRoleError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError")
                .path("reportGameResult.leagueId")
                .entity(String.class)
                .isEqualTo("100");
    }

    @Test
    void reportGameResult_cancelledGame_returnsGameNotReportableError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.report(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameNotReportableException(GAME_ID, GameStatus.CANCELLED));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on GameNotReportableError { message gameId gameStatus }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotReportableError")
                .path("reportGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200")
                .path("reportGameResult.gameStatus")
                .entity(String.class)
                .isEqualTo("CANCELLED");
    }

    @Test
    void reportGameResult_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.report(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(7L));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("reportGameResult.leagueId")
                .entity(String.class)
                .isEqualTo("7")
                .path("reportGameResult.message")
                .entity(String.class)
                .isEqualTo("League 7 is archived");
    }

    // =========================================================================
    // reportGameResultWithScore
    // =========================================================================

    @Test
    void reportGameResultWithScore_happyPath_basketball_returnsReportGameResultResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubScoresConverter();
        stubResultConverter(GAME_ID);
        when(gameResultService.reportWithScore(
                        eq(GAME_ID), any(ReportWithScoreInput.class), any(PlaygroundPrincipal.class)))
                .thenReturn(buildGameResult(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResultWithScore(input: {
                            gameId: "200",
                            scores: { basketball: { teamScores: [
                              { teamInstanceId: "300", value: 90 },
                              { teamInstanceId: "301", value: 85 }
                            ] } }
                          }) {
                            __typename
                            ... on ReportGameResultResponse { result { id } }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse")
                .path("reportGameResultWithScore.result.id")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameResultWithScore_sportMismatch_returnsScoreValidationError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubScoresConverter();
        when(gameResultService.reportWithScore(
                        eq(GAME_ID), any(ReportWithScoreInput.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new ScoreValidationException(ScoreErrorCode.SPORT_MISMATCH, "Sport mismatch"));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResultWithScore(input: {
                            gameId: "200",
                            scores: { basketball: { teamScores: [
                              { teamInstanceId: "300", value: 90 },
                              { teamInstanceId: "301", value: 85 }
                            ] } }
                          }) {
                            __typename
                            ... on ScoreValidationError { message code gameId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("ScoreValidationError")
                .path("reportGameResultWithScore.code")
                .entity(String.class)
                .isEqualTo("SPORT_MISMATCH")
                .path("reportGameResultWithScore.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameResultWithScore_wrongTeamCount_returnsScoreValidationError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubScoresConverter();
        when(gameResultService.reportWithScore(
                        eq(GAME_ID), any(ReportWithScoreInput.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new ScoreValidationException(ScoreErrorCode.WRONG_TEAM_COUNT, "Need exactly 2 teams"));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResultWithScore(input: {
                            gameId: "200",
                            scores: { basketball: { teamScores: [
                              { teamInstanceId: "300", value: 90 }
                            ] } }
                          }) {
                            __typename
                            ... on ScoreValidationError { message code gameId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("ScoreValidationError")
                .path("reportGameResultWithScore.code")
                .entity(String.class)
                .isEqualTo("WRONG_TEAM_COUNT")
                .path("reportGameResultWithScore.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameResultWithScore_negativeScore_returnsTeamScoreError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubScoresConverter();
        when(gameResultService.reportWithScore(
                        eq(GAME_ID), any(ReportWithScoreInput.class), any(PlaygroundPrincipal.class)))
                .thenThrow(
                        new TeamScoreException(ScoreErrorCode.NEGATIVE_SCORE, TEAM_INSTANCE_ID, "Score must be >= 0"));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResultWithScore(input: {
                            gameId: "200",
                            scores: { basketball: { teamScores: [
                              { teamInstanceId: "300", value: -1 },
                              { teamInstanceId: "301", value: 85 }
                            ] } }
                          }) {
                            __typename
                            ... on TeamScoreError { message code gameId teamInstanceId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("TeamScoreError")
                .path("reportGameResultWithScore.code")
                .entity(String.class)
                .isEqualTo("NEGATIVE_SCORE")
                .path("reportGameResultWithScore.gameId")
                .entity(String.class)
                .isEqualTo("200")
                .path("reportGameResultWithScore.teamInstanceId")
                .entity(String.class)
                .isEqualTo("300");
    }

    @Test
    void reportGameResultWithScore_duplicateTeam_returnsTeamScoreError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubScoresConverter();
        when(gameResultService.reportWithScore(
                        eq(GAME_ID), any(ReportWithScoreInput.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new TeamScoreException(ScoreErrorCode.DUPLICATE_TEAM, TEAM_INSTANCE_ID, "Duplicate team"));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResultWithScore(input: {
                            gameId: "200",
                            scores: { basketball: { teamScores: [
                              { teamInstanceId: "300", value: 90 },
                              { teamInstanceId: "300", value: 85 }
                            ] } }
                          }) {
                            __typename
                            ... on TeamScoreError { code gameId teamInstanceId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("TeamScoreError")
                .path("reportGameResultWithScore.code")
                .entity(String.class)
                .isEqualTo("DUPLICATE_TEAM")
                .path("reportGameResultWithScore.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameResultWithScore_teamNotOnGame_returnsTeamScoreError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubScoresConverter();
        when(gameResultService.reportWithScore(
                        eq(GAME_ID), any(ReportWithScoreInput.class), any(PlaygroundPrincipal.class)))
                .thenThrow(
                        new TeamScoreException(ScoreErrorCode.TEAM_NOT_ON_GAME, TEAM_INSTANCE_ID, "Team not on game"));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResultWithScore(input: {
                            gameId: "200",
                            scores: { basketball: { teamScores: [
                              { teamInstanceId: "300", value: 90 },
                              { teamInstanceId: "999", value: 85 }
                            ] } }
                          }) {
                            __typename
                            ... on TeamScoreError { code gameId teamInstanceId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("TeamScoreError")
                .path("reportGameResultWithScore.code")
                .entity(String.class)
                .isEqualTo("TEAM_NOT_ON_GAME")
                .path("reportGameResultWithScore.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameResultWithScore_scoreNotEntered_returnsScoreNotEnteredError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubScoresConverter();
        when(gameResultService.reportWithScore(
                        eq(GAME_ID), any(ReportWithScoreInput.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new ScoreNotEnteredException(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResultWithScore(input: {
                            gameId: "200",
                            scores: { basketball: { teamScores: [
                              { teamInstanceId: "300", value: 90 },
                              { teamInstanceId: "301", value: 90 }
                            ] } }
                          }) {
                            __typename
                            ... on ScoreNotEnteredError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("ScoreNotEnteredError")
                .path("reportGameResultWithScore.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameResultWithScore_alreadyConfirmed_returnsGameResultAlreadyConfirmedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubScoresConverter();
        when(gameResultService.reportWithScore(
                        eq(GAME_ID), any(ReportWithScoreInput.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameResultAlreadyConfirmedException(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResultWithScore(input: {
                            gameId: "200",
                            scores: { basketball: { teamScores: [
                              { teamInstanceId: "300", value: 90 },
                              { teamInstanceId: "301", value: 85 }
                            ] } }
                          }) {
                            __typename
                            ... on GameResultAlreadyConfirmedError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("GameResultAlreadyConfirmedError")
                .path("reportGameResultWithScore.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameResultWithScore_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubScoresConverter();
        when(gameResultService.reportWithScore(
                        eq(GAME_ID), any(ReportWithScoreInput.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(7L));

        graphQlTester
                .document("""
                        mutation {
                          reportGameResultWithScore(input: {
                            gameId: "200",
                            scores: { basketball: { teamScores: [
                              { teamInstanceId: "300", value: 90 },
                              { teamInstanceId: "301", value: 85 }
                            ] } }
                          }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("reportGameResultWithScore.leagueId")
                .entity(String.class)
                .isEqualTo("7")
                .path("reportGameResultWithScore.message")
                .entity(String.class)
                .isEqualTo("League 7 is archived");
    }

    // =========================================================================
    // confirmGameResult
    // =========================================================================

    @Test
    void confirmGameResult_happyPath_returnsConfirmGameResultResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        stubResultConverter(GAME_ID);
        Game finalized = new Game();
        finalized.setId(GAME_ID);
        finalized.setGameStatus(GameStatus.FINALIZED);
        GameGraphQLDto finalizedDto = new GameGraphQLDto();
        finalizedDto.setId(GAME_ID);
        finalizedDto.setGameStatus(GameStatus.FINALIZED);
        when(conversionService.convert(finalized, GameGraphQLDto.class)).thenReturn(finalizedDto);
        when(gameResultService.confirm(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenReturn(new ConfirmedGameResult(buildGameResult(GAME_ID), finalized));

        graphQlTester
                .document("""
                        mutation {
                          confirmGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on ConfirmGameResultResponse { result { id } game { id gameStatus } }
                          }
                        }
                        """)
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse")
                .path("confirmGameResult.result.id")
                .entity(String.class)
                .isEqualTo("200")
                .path("confirmGameResult.game.id")
                .entity(String.class)
                .isEqualTo("200")
                .path("confirmGameResult.game.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED");
    }

    @Test
    void confirmGameResult_scoreNotEntered_mapsToScoreNotEnteredError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.confirm(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new ScoreNotEnteredException(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          confirmGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on ScoreNotEnteredError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ScoreNotEnteredError")
                .path("confirmGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void confirmGameResult_finalizedGame_returnsGameNotReportableError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.confirm(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameNotReportableException(GAME_ID, GameStatus.FINALIZED));

        graphQlTester
                .document("""
                        mutation {
                          confirmGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on GameNotReportableError { gameId gameStatus }
                          }
                        }
                        """)
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotReportableError")
                .path("confirmGameResult.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED");
    }

    @Test
    void confirmGameResult_gameNotFound_returnsGameNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.confirm(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameNotFoundException(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          confirmGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on GameNotFoundError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("confirmGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void confirmGameResult_notReported_returnsGameResultNotReportedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.confirm(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameResultNotReportedException(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          confirmGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on GameResultNotReportedError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameResultNotReportedError")
                .path("confirmGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void confirmGameResult_alreadyConfirmed_returnsGameResultAlreadyConfirmedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.confirm(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new GameResultAlreadyConfirmedException(GAME_ID));

        graphQlTester
                .document("""
                        mutation {
                          confirmGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on GameResultAlreadyConfirmedError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameResultAlreadyConfirmedError")
                .path("confirmGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void confirmGameResult_selfConfirmBlocked_returnsSelfConfirmBlockedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.confirm(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new SelfConfirmBlockedException(GAME_ID, USER_ID));

        graphQlTester
                .document("""
                        mutation {
                          confirmGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on SelfConfirmBlockedError { message gameId userId }
                          }
                        }
                        """)
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("SelfConfirmBlockedError")
                .path("confirmGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200")
                .path("confirmGameResult.userId")
                .entity(String.class)
                .isEqualTo("1");
    }

    @Test
    void confirmGameResult_insufficientRole_returnsInsufficientLeagueRoleError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.confirm(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new InsufficientLeagueRoleException(LEAGUE_ID, "MEMBER"));

        graphQlTester
                .document("""
                        mutation {
                          confirmGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on InsufficientLeagueRoleError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError")
                .path("confirmGameResult.leagueId")
                .entity(String.class)
                .isEqualTo("100");
    }

    @Test
    void confirmGameResult_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        when(gameResultService.confirm(eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenThrow(new LeagueArchivedException(7L));

        graphQlTester
                .document("""
                        mutation {
                          confirmGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("confirmGameResult.leagueId")
                .entity(String.class)
                .isEqualTo("7")
                .path("confirmGameResult.message")
                .entity(String.class)
                .isEqualTo("League 7 is archived");
    }

    // =========================================================================
    // disputeGameResult
    // =========================================================================

    @Test
    void disputeGameResult_happyPath_returnsDisputeGameResultResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        Game game = new Game();
        game.setId(GAME_ID);
        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(GAME_ID);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(gameDto);
        when(gameResultService.dispute(eq(GAME_ID), eq("Score was wrong"), any(PlaygroundPrincipal.class)))
                .thenReturn(game);

        graphQlTester
                .document("""
                        mutation {
                          disputeGameResult(input: { gameId: "200", note: "Score was wrong" }) {
                            __typename
                            ... on DisputeGameResultResponse { game { id gameStatus } }
                          }
                        }
                        """)
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("DisputeGameResultResponse")
                .path("disputeGameResult.game.id")
                .entity(String.class)
                .isEqualTo("200")
                .path("disputeGameResult.game.gameStatus")
                .entity(String.class)
                .isEqualTo("SCHEDULED");
    }

    @Test
    void disputeGameResult_alreadyConfirmed_returnsGameResultAlreadyConfirmedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new GameResultAlreadyConfirmedException(GAME_ID))
                .when(gameResultService)
                .dispute(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          disputeGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on GameResultAlreadyConfirmedError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameResultAlreadyConfirmedError")
                .path("disputeGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void disputeGameResult_gameNotReportable_returnsGameNotReportableError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new GameNotReportableException(GAME_ID, GameStatus.FORFEITED))
                .when(gameResultService)
                .dispute(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          disputeGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on GameNotReportableError { gameId gameStatus }
                          }
                        }
                        """)
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotReportableError")
                .path("disputeGameResult.gameStatus")
                .entity(String.class)
                .isEqualTo("FORFEITED");
    }

    @Test
    void disputeGameResult_noteOver1000Chars_isTopLevelBadRequest() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());

        graphQlTester
                .document("""
                        mutation {
                          disputeGameResult(input: { gameId: "200", note: "%s" }) { __typename }
                        }
                        """.formatted("n".repeat(1001)))
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "BAD_REQUEST".equals(error.getErrorType().toString()))
                .verify()
                .path("disputeGameResult")
                .pathDoesNotExist();
        verifyNoInteractions(gameResultService);
    }

    @Test
    void disputeGameResult_rateLimited_returnsRateLimitError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        long retryAfterNanos = TimeUnit.SECONDS.toNanos(30);
        doThrow(new RateLimitException("Rate limit exceeded", retryAfterNanos))
                .when(gameResultService)
                .dispute(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          disputeGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on RateLimitError { message retryAfterSeconds }
                          }
                        }
                        """)
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("RateLimitError")
                .path("disputeGameResult.retryAfterSeconds")
                .entity(Integer.class)
                .isEqualTo(30);
    }

    @Test
    void disputeGameResult_gameNotFound_returnsGameNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new GameNotFoundException(GAME_ID))
                .when(gameResultService)
                .dispute(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          disputeGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on GameNotFoundError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("disputeGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void disputeGameResult_notReported_returnsGameResultNotReportedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new GameResultNotReportedException(GAME_ID))
                .when(gameResultService)
                .dispute(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          disputeGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on GameResultNotReportedError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameResultNotReportedError")
                .path("disputeGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void disputeGameResult_insufficientRole_returnsInsufficientLeagueRoleError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new InsufficientLeagueRoleException(LEAGUE_ID, "MEMBER"))
                .when(gameResultService)
                .dispute(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          disputeGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on InsufficientLeagueRoleError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError")
                .path("disputeGameResult.leagueId")
                .entity(String.class)
                .isEqualTo("100");
    }

    @Test
    void disputeGameResult_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new LeagueArchivedException(7L))
                .when(gameResultService)
                .dispute(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          disputeGameResult(input: { gameId: "200" }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("disputeGameResult.leagueId")
                .entity(String.class)
                .isEqualTo("7")
                .path("disputeGameResult.message")
                .entity(String.class)
                .isEqualTo("League 7 is archived");
    }

    // =========================================================================
    // voidGameResult
    // =========================================================================

    @Test
    void voidGameResult_happyPath_returnsVoidGameResultResponse() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        Game game = new Game();
        game.setId(GAME_ID);
        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(GAME_ID);
        gameDto.setGameStatus(GameStatus.COMPLETE);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(gameDto);
        when(gameResultService.voidResult(eq(GAME_ID), eq("Wrong scorer"), any(PlaygroundPrincipal.class)))
                .thenReturn(game);

        graphQlTester
                .document("""
                        mutation {
                          voidGameResult(input: { gameId: "200", reason: "Wrong scorer" }) {
                            __typename
                            ... on VoidGameResultResponse { game { id gameStatus } }
                          }
                        }
                        """)
                .execute()
                .path("voidGameResult.__typename")
                .entity(String.class)
                .isEqualTo("VoidGameResultResponse")
                .path("voidGameResult.game.id")
                .entity(String.class)
                .isEqualTo("200")
                .path("voidGameResult.game.gameStatus")
                .entity(String.class)
                .isEqualTo("COMPLETE");
    }

    @Test
    void voidGameResult_notConfirmed_returnsGameResultNotConfirmedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new GameResultNotConfirmedException(GAME_ID))
                .when(gameResultService)
                .voidResult(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          voidGameResult(input: { gameId: "200", reason: "r" }) {
                            __typename
                            ... on GameResultNotConfirmedError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("voidGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameResultNotConfirmedError")
                .path("voidGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void voidGameResult_notReported_returnsGameResultNotReportedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new GameResultNotReportedException(GAME_ID))
                .when(gameResultService)
                .voidResult(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          voidGameResult(input: { gameId: "200", reason: "r" }) {
                            __typename
                            ... on GameResultNotReportedError { gameId }
                          }
                        }
                        """)
                .execute()
                .path("voidGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameResultNotReportedError");
    }

    @Test
    void voidGameResult_gameNotReportable_returnsGameNotReportableError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new GameNotReportableException(GAME_ID, GameStatus.FORFEITED))
                .when(gameResultService)
                .voidResult(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          voidGameResult(input: { gameId: "200", reason: "r" }) {
                            __typename
                            ... on GameNotReportableError { gameStatus }
                          }
                        }
                        """)
                .execute()
                .path("voidGameResult.gameStatus")
                .entity(String.class)
                .isEqualTo("FORFEITED");
    }

    @Test
    void voidGameResult_gameNotFound_returnsGameNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new GameNotFoundException(GAME_ID))
                .when(gameResultService)
                .voidResult(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          voidGameResult(input: { gameId: "200", reason: "r" }) {
                            __typename
                            ... on GameNotFoundError { gameId }
                          }
                        }
                        """)
                .execute()
                .path("voidGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("voidGameResult.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void voidGameResult_insufficientRole_returnsInsufficientLeagueRoleError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new InsufficientLeagueRoleException(LEAGUE_ID, "LEAGUE_ADMIN"))
                .when(gameResultService)
                .voidResult(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          voidGameResult(input: { gameId: "200", reason: "r" }) {
                            __typename
                            ... on InsufficientLeagueRoleError { leagueId }
                          }
                        }
                        """)
                .execute()
                .path("voidGameResult.leagueId")
                .entity(String.class)
                .isEqualTo("100");
    }

    @Test
    void voidGameResult_leagueArchived_returnsLeagueArchivedError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new LeagueArchivedException(7L))
                .when(gameResultService)
                .voidResult(eq(GAME_ID), any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          voidGameResult(input: { gameId: "200", reason: "r" }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("voidGameResult.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("voidGameResult.leagueId")
                .entity(String.class)
                .isEqualTo("7")
                .path("voidGameResult.message")
                .entity(String.class)
                .isEqualTo("League 7 is archived");
    }

    @Test
    void voidGameResult_blankReason_isTopLevelBadRequest() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());

        graphQlTester
                .document("""
                        mutation {
                          voidGameResult(input: { gameId: "200", reason: "  " }) { __typename }
                        }
                        """)
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "BAD_REQUEST".equals(error.getErrorType().toString()))
                .verify()
                .path("voidGameResult")
                .pathDoesNotExist();
        verifyNoInteractions(gameResultService);
    }

    @Test
    void voidGameResult_reasonOver1000Chars_isTopLevelBadRequest() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());

        graphQlTester
                .document("""
                        mutation {
                          voidGameResult(input: { gameId: "200", reason: "%s" }) { __typename }
                        }
                        """.formatted("r".repeat(1001)))
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "BAD_REQUEST".equals(error.getErrorType().toString()))
                .verify()
                .path("voidGameResult")
                .pathDoesNotExist();
        verifyNoInteractions(gameResultService);
    }
}
