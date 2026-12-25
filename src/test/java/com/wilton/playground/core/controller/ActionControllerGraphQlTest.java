package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameCapabilityService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({ActionController.class, GameController.class, GameParticipantController.class})
class ActionControllerGraphQlTest extends AbstractGraphQlTest {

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
                participants(first: 10) {
                  edges { node { ... on TeamInstance { can(action: %s) } } }
                }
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
    private GameParticipantService gameParticipantService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    @SuppressWarnings("unused")
    private UserRosterCommands userRosterCommands;

    @MockitoBean
    @SuppressWarnings("unused")
    private GameLifecycleService gameLifecycleService;

    @MockitoBean
    @SuppressWarnings("unused")
    private GameCapabilityService gameCapabilityService;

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
    private ParticipantMetadataService participantMetadataService;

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
        TeamInstance team = new TeamInstance();
        team.setId(TEAM_ID);
        TeamInstanceGraphQLDto teamDto = new TeamInstanceGraphQLDto();
        teamDto.setId(TEAM_ID);
        teamDto.setGameId(GAME_ID);

        when(gameService.getGameStrict(eq(GAME_ID), any(PlaygroundPrincipal.class), isNull()))
                .thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(gameDto);
        when(gameParticipantService.getTeamInstancesByGameId(eq(GAME_ID), any(Scrollable.class), any()))
                .thenReturn(Window.from(List.of(team), ScrollPosition::offset, false));
        when(conversionService.convert(team, TeamInstanceGraphQLDto.class)).thenReturn(teamDto);
    }

    @Test
    void signedIn_theQuestionsAboutAGame_areAnsweredTogether() {
        PlaygroundPrincipal principal = TestConstants.principal1();
        setAuthentication(principal);
        GameQuestion update = GameQuestion.ofGame(GAME_ID, Action.UPDATE);
        GameQuestion delete = GameQuestion.ofGame(GAME_ID, Action.DELETE);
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
        GameQuestion join = GameQuestion.ofTeam(GAME_ID, TEAM_ID, Action.JOIN);
        when(gameActions.can(Set.of(join), principal)).thenReturn(Map.of(join, true));

        teamCan(Action.JOIN)
                .path("game.participants.edges[0].node.can")
                .entity(Boolean.class)
                .isEqualTo(true);
        verify(gameActions).can(Set.of(join), principal);
    }

    @Test
    void signedOut_isAnsweredFalse_withoutAskingTheRules() {
        signOut();
        assertEverythingIsFalse();

        setAuthentication(SecurityUtil.getAnonymousUser());
        assertEverythingIsFalse();

        verifyNoInteractions(gameActions);
    }

    @Test
    void aNonsenseAction_isAnError_signedInAndSignedOut() {
        signOut();
        assertIsAnError(teamCan(Action.START));

        setAuthentication(TestConstants.principal1());
        assertIsAnError(teamCan(Action.START));

        verifyNoInteractions(gameActions);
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
        teamCan(Action.JOIN)
                .path("game.participants.edges[0].node.can")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    private static void assertIsAnError(GraphQlTester.Response response) {
        response.errors()
                .satisfy(errors -> assertThat(errors)
                        .singleElement()
                        .satisfies(error -> assertThat(error.getPath()).endsWith("can")));
    }

    private GraphQlTester.Response teamCan(Action action) {
        return graphQlTester.document(TEAM_CAN.formatted(action)).execute();
    }
}
