package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameResultGraphQLDto;
import com.wilton.playground.core.controller.dto.GameResultGraphQLDto.GameResultState;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.StatedResult;
import com.wilton.playground.core.service.GameResultReads;
import com.wilton.playground.core.service.GameResults;
import com.wilton.playground.core.service.GameSideService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(GameResultController.class)
class GameResultControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GAME_ID = 200L;
    private static final Long SIDE_ID = 300L;

    @MockitoBean
    private GameResults gameResults;

    @MockitoBean
    private GameResultReads gameResultReads;

    @MockitoBean
    private GameSideService gameSideService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    private GameResultController controller;

    private PlaygroundPrincipal principal;

    @BeforeEach
    void signIn() {
        principal = TestConstants.principal1();
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        when(gameGraphQLDtoFactory.create(any())).thenReturn(game(GameStatus.COMPLETE, null));
    }

    @Test
    void theTotalsArriveBySide() {
        when(gameResults.report(GAME_ID, Map.of(300L, 90, 301L, 85), principal)).thenReturn(new Game());

        assertAnswer(
                "reportGameResult(input: { gameId: 200, totals: [{ sideId: 300, total: 90 }, { sideId: 301, total: 85 }] })",
                "ReportGameResultResponse");
    }

    @Test
    void oneSideTwice_doesNotReachTheService() {
        assertBadRequest(
                "reportGameResult(input: { gameId: 200, totals: [{ sideId: 300, total: 90 }, { sideId: 300, total: 85 }] })");
    }

    @Test
    void aForfeitOfBothTeams_hasNoWinner() {
        when(gameResults.forfeit(GAME_ID, null, principal)).thenReturn(new Game());

        assertAnswer("forfeitGame(input: { gameId: 200 })", "ForfeitGameResponse");
        verify(gameResults).forfeit(GAME_ID, null, principal);
    }

    @Test
    void aReasonThatIsBlankOrTooLong_isABadRequest() {
        for (String reason : List.of("", "   ", "x".repeat(1001))) {
            assertBadRequest("reopenGameResult(input: { gameId: 200, reason: \"%s\" })".formatted(reason));
        }
    }

    @Test
    void aNoteThatIsTooLong_isABadRequest() {
        assertBadRequest("disputeGameResult(input: { gameId: 200, note: \"%s\" })".formatted("x".repeat(1001)));
    }

    @ParameterizedTest
    @EnumSource(
            value = GameStatus.class,
            names = {"SCHEDULED", "IN_PROGRESS", "CANCELLED"})
    void aGameThatIsNotOver_hasNoResult(GameStatus status) {
        assertThat(resultOf(game(status, 7L))).isNull();
    }

    @ParameterizedTest
    @CsvSource({
        ", false, , FINAL, false",
        ", true, , FINAL, false",
        ", false, WON_NOT_COUNTED, FINAL, true",
        "7, false, , NOT_CONFIRMED, false",
        "7, true, , FINAL, false",
        "7, true, FORFEIT, FORFEIT, true"
    })
    void theStateOfAGameThatIsOver(
            Long leagueId, boolean confirmed, StatedResult stated, GameResultState state, boolean isStated) {
        GameResult row = new GameResult(GAME_ID);
        if (confirmed) {
            row.confirm(null, Instant.EPOCH);
        }
        row.state(stated, stated == null ? null : SIDE_ID);
        when(gameResultReads.resultsOf(Set.of(GAME_ID))).thenReturn(Map.of(GAME_ID, row));

        assertThat(resultOf(game(GameStatus.COMPLETE, leagueId)))
                .isEqualTo(new GameResultGraphQLDto(GAME_ID, state, isStated));
    }

    @Test
    void aLeagueGameWithoutARow_isNotConfirmed() {
        assertThat(resultOf(game(GameStatus.COMPLETE, 7L)))
                .isEqualTo(new GameResultGraphQLDto(GAME_ID, GameResultState.NOT_CONFIRMED, false));
    }

    private GameResultGraphQLDto resultOf(GameGraphQLDto game) {
        return controller.result(List.of(game)).get(game);
    }

    private static GameGraphQLDto game(GameStatus status, Long leagueId) {
        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(GAME_ID);
        dto.setGameStatus(status);
        dto.setLeagueId(leagueId);
        return dto;
    }

    private GraphQlTester.Response send(String mutation) {
        return graphQlTester
                .document("mutation { answer: " + mutation + " { __typename } }")
                .execute();
    }

    private void assertAnswer(String mutation, String type) {
        send(mutation).path("answer.__typename").entity(String.class).isEqualTo(type);
    }

    private void assertBadRequest(String mutation) {
        send(mutation)
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .singleElement()
                        .extracting(ResponseError::getErrorType)
                        .hasToString("BAD_REQUEST"));
        verifyNoInteractions(gameResults);
    }
}
