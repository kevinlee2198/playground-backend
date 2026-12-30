package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameSideAction;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({GameActionController.class, GameController.class, GameSideController.class})
@Import(AthletesAsShown.class)
class GameActionControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GAME_ID = 1L;
    private static final Long TEAM_ID = 10L;
    private static final String GAME_CAN = """
            query {
              game(id: 1) {
                canUpdate: can(action: UPDATE)
                canDelete: can(action: DELETE)
              }
            }
            """;
    private static final String TEAM_CAN = """
            query {
              game(id: 1) {
                sides { can(action: JOIN) }
              }
            }
            """;

    @MockitoBean
    private GameActions gameActions;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @MockitoBean
    private GameSideService gameSideService;

    @MockitoBean
    @SuppressWarnings("unused")
    private ConversionService conversionService;

    @MockitoBean
    @SuppressWarnings("unused")
    private UserRosterCommands userRosterCommands;

    @MockitoBean
    @SuppressWarnings("unused")
    private GameLifecycleService gameLifecycleService;

    @MockitoBean
    @SuppressWarnings("unused")
    private GameMetadataService gameMetadataService;

    @MockitoBean
    @SuppressWarnings("unused")
    private GameRepository gameRepository;

    @MockitoBean
    @SuppressWarnings("unused")
    private FollowingActivityFeedService followingActivityFeedService;

    @MockitoBean
    @SuppressWarnings("unused")
    private PlaygroundUserService playgroundUserService;

    @BeforeEach
    void setUpAGameWithATeam() {
        Game game = TestConstants.basketballGame(GAME_ID);
        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(GAME_ID);
        gameDto.setSportType(SportType.BASKETBALL);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setParticipationType(ParticipationType.TEAM);
        GameSide team = new GameSide();
        team.setId(TEAM_ID);
        team.setGame(game);

        when(gameService.getGameStrict(eq(GAME_ID), any(), isNull())).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(gameDto);
        when(gameSideService.getSidesByGameIds(Set.of(GAME_ID))).thenReturn(Map.of(GAME_ID, List.of(team)));
    }

    @Test
    void signedIn_theQuestionsAboutAGame_areAnsweredTogether() {
        PlaygroundPrincipal principal = TestConstants.principal1();
        setAuthentication(principal);
        GameQuestion update = GameQuestion.ofGame(GAME_ID, GameAction.UPDATE);
        GameQuestion delete = GameQuestion.ofGame(GAME_ID, GameAction.DELETE);
        when(gameActions.can(Set.of(update, delete), principal)).thenReturn(Map.of(update, true, delete, false));

        GraphQlTester.Response response = graphQlTester.document(GAME_CAN).execute();

        response.path("game.canUpdate").entity(Boolean.class).isEqualTo(true);
        response.path("game.canDelete").entity(Boolean.class).isEqualTo(false);
        verify(gameActions).can(Set.of(update, delete), principal);
        verifyNoMoreInteractions(gameActions);
    }

    @Test
    void signedIn_joiningATeam_asksAboutThatTeam() {
        PlaygroundPrincipal principal = TestConstants.principal1();
        setAuthentication(principal);
        GameQuestion join = GameQuestion.ofSide(GAME_ID, TEAM_ID, GameSideAction.JOIN);
        when(gameActions.can(Set.of(join), principal)).thenReturn(Map.of(join, true));

        teamCanBeJoined().isEqualTo(true);
    }

    @Test
    void signedOut_isAnsweredFalse_withoutAskingTheRules() {
        signOut();

        assertEverythingIsFalse();

        verifyNoInteractions(gameActions);
    }

    @Test
    void signedOut_theQuestionAboutAnswering_isAsked() {
        signOut();
        GameQuestion answer = GameQuestion.ofGame(GAME_ID, GameAction.ANSWER);
        when(gameActions.can(Set.of(answer), null)).thenReturn(Map.of(answer, true));

        graphQlTester
                .document("query { game(id: %s) { can(action: ANSWER) } }".formatted(GAME_ID))
                .execute()
                .path("game.can")
                .entity(Boolean.class)
                .isEqualTo(true);
    }

    private static void signOut() {
        SecurityContextHolder.getContext()
                .setAuthentication(new AnonymousAuthenticationToken(
                        "anonymous", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
    }

    private void assertEverythingIsFalse() {
        GraphQlTester.Response game = graphQlTester.document(GAME_CAN).execute();
        game.path("game.canUpdate").entity(Boolean.class).isEqualTo(false);
        game.path("game.canDelete").entity(Boolean.class).isEqualTo(false);
        teamCanBeJoined().isEqualTo(false);
    }

    private GraphQlTester.Entity<Boolean, ?> teamCanBeJoined() {
        return graphQlTester
                .document(TEAM_CAN)
                .execute()
                .path("game.sides[0].can")
                .entity(Boolean.class);
    }
}
