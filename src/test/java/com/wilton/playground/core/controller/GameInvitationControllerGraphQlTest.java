package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameInvitationGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameInvitationStatus;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.exception.AlreadyInvitedException;
import com.wilton.playground.core.exception.InvalidInvitationStatusException;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameCapabilityService;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMemberService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({GameInvitationController.class, GameController.class})
class GameInvitationControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private GameInvitationService gameInvitationService;

    @MockitoBean
    private GameMemberService gameMemberService;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private GameLifecycleService gameLifecycleService;

    @MockitoBean
    private GameCapabilityService gameCapabilityService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private FollowingActivityFeedService followingActivityFeedService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    // =========================================================================
    // Helpers
    // =========================================================================

    private Game buildGame(Long gameId) {
        Game game = new Game();
        game.setId(gameId);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        return game;
    }

    private GameInvitation buildInvitation(Long id, Long gameId, Long inviterId, Long inviteeId) {
        PlaygroundUser inviter = new PlaygroundUser();
        inviter.setId(inviterId);

        PlaygroundUser invitee = new PlaygroundUser();
        invitee.setId(inviteeId);

        GameInvitation invitation = new GameInvitation();
        invitation.setId(id);
        invitation.setGame(buildGame(gameId));
        invitation.setInviter(inviter);
        invitation.setInvitee(invitee);
        invitation.setStatus(GameInvitationStatus.PENDING);
        invitation.setCreatedDate(Instant.parse("2026-03-01T10:00:00Z"));

        return invitation;
    }

    private GameGraphQLDto buildGameDto(Long gameId) {
        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(gameId);
        gameDto.setSportType(SportType.BASKETBALL);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        gameDto.setVisibility(GameVisibility.PUBLIC);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);
        return gameDto;
    }

    private void stubConversionService() {
        when(conversionService.convert(any(GameInvitation.class), eq(GameInvitationGraphQLDto.class)))
                .thenAnswer(inv -> {
                    GameInvitation i = inv.getArgument(0);
                    return new GameInvitationGraphQLDto(
                            i.getId(),
                            i.getGame().getId(),
                            i.getInviter().getId(),
                            i.getInvitee().getId(),
                            i.getStatus(),
                            i.getAcceptedDate(),
                            i.getCreatedDate());
                });
    }

    private void stubGameQuery(Long gameId, PlaygroundPrincipal principal, GameGraphQLDto gameDto) {
        Game game = buildGame(gameId);
        when(gameService.getGameStrict(eq(gameId), eq(principal))).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(gameDto);
    }

    // =========================================================================
    // Mutation: sendGameInvitation — success
    // =========================================================================

    @Test
    void sendGameInvitation_success_returnsSendGameInvitationResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubConversionService();

        GameInvitation invitation = buildInvitation(10L, 1L, 1L, 2L);
        when(gameInvitationService.sendInvitation(eq(1L), eq(2L), eq(principal)))
                .thenReturn(invitation);

        graphQlTester
                .document("""
                        mutation {
                          sendGameInvitation(input: { gameId: 1, userId: 2 }) {
                            __typename
                            ... on SendGameInvitationResponse {
                              invitation {
                                id
                                status
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("sendGameInvitation.__typename")
                .entity(String.class)
                .isEqualTo("SendGameInvitationResponse")
                .path("sendGameInvitation.invitation.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("sendGameInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("PENDING");
    }

    // =========================================================================
    // Mutation: sendGameInvitation — game not found
    // =========================================================================

    @Test
    void sendGameInvitation_gameNotFound_returnsGameNotFoundError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        when(gameInvitationService.sendInvitation(eq(99L), eq(2L), eq(principal)))
                .thenThrow(new ResourceNotFoundException("game", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          sendGameInvitation(input: { gameId: 99, userId: 2 }) {
                            __typename
                            ... on GameNotFoundError {
                              message
                              gameId
                            }
                          }
                        }
                        """)
                .execute()
                .path("sendGameInvitation.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("sendGameInvitation.gameId")
                .entity(String.class)
                .isEqualTo("99");
    }

    // =========================================================================
    // Mutation: sendGameInvitation — already invited
    // =========================================================================

    @Test
    void sendGameInvitation_alreadyInvited_returnsAlreadyInvitedError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        when(gameInvitationService.sendInvitation(eq(1L), eq(2L), eq(principal)))
                .thenThrow(new AlreadyInvitedException(2L, 1L));

        graphQlTester
                .document("""
                        mutation {
                          sendGameInvitation(input: { gameId: 1, userId: 2 }) {
                            __typename
                            ... on AlreadyInvitedError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("sendGameInvitation.__typename")
                .entity(String.class)
                .isEqualTo("AlreadyInvitedError");
    }

    @Test
    void sendGameInvitation_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        when(gameInvitationService.sendInvitation(eq(7L), eq(2L), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError("sendGameInvitation(input: { gameId: 7, userId: 2 })", "sendGameInvitation");
    }

    @Test
    void sendGameInvitations_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        when(gameInvitationService.sendInvitations(eq(7L), eq(List.of(2L, 3L)), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError("sendGameInvitations(input: { gameId: 7, userIds: [2, 3] })", "sendGameInvitations");
    }

    private void assertGameReadOnlyError(String call, String field) {
        graphQlTester
                .document("mutation { " + call + " { __typename ... on GameReadOnlyError { message gameId } } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .isEqualTo("GameReadOnlyError")
                .path(field + ".gameId")
                .entity(String.class)
                .isEqualTo("7")
                .path(field + ".message")
                .entity(String.class)
                .isEqualTo("Game 7 is read-only: its league or group is archived");
    }

    // =========================================================================
    // Mutation: acceptGameInvitation — success
    // =========================================================================

    @Test
    void acceptGameInvitation_success_returnsAcceptGameInvitationResponse() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubConversionService();

        GameInvitation invitation = buildInvitation(10L, 1L, 1L, 2L);
        invitation.setStatus(GameInvitationStatus.ACCEPTED);
        invitation.setAcceptedDate(Instant.parse("2026-03-05T12:00:00Z"));
        when(gameInvitationService.acceptInvitation(eq(10L), eq(principal))).thenReturn(invitation);

        graphQlTester
                .document("""
                        mutation {
                          acceptGameInvitation(input: { invitationId: 10 }) {
                            __typename
                            ... on AcceptGameInvitationResponse {
                              invitation {
                                id
                                status
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("acceptGameInvitation.__typename")
                .entity(String.class)
                .isEqualTo("AcceptGameInvitationResponse")
                .path("acceptGameInvitation.invitation.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("acceptGameInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    // =========================================================================
    // Mutation: acceptGameInvitation — not found
    // =========================================================================

    @Test
    void acceptGameInvitation_notFound_returnsInvitationNotFoundError() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        when(gameInvitationService.acceptInvitation(eq(99L), eq(principal)))
                .thenThrow(new ResourceNotFoundException("invitation", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          acceptGameInvitation(input: { invitationId: 99 }) {
                            __typename
                            ... on InvitationNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("acceptGameInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InvitationNotFoundError");
    }

    // =========================================================================
    // Mutation: declineGameInvitation — success
    // =========================================================================

    @Test
    void declineGameInvitation_success_returnsDeclineGameInvitationResponse() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        graphQlTester
                .document("""
                        mutation {
                          declineGameInvitation(input: { invitationId: 10 }) {
                            __typename
                            ... on DeclineGameInvitationResponse {
                              id
                            }
                          }
                        }
                        """)
                .execute()
                .path("declineGameInvitation.__typename")
                .entity(String.class)
                .isEqualTo("DeclineGameInvitationResponse")
                .path("declineGameInvitation.id")
                .entity(String.class)
                .isEqualTo("10");
    }

    // =========================================================================
    // Mutation: cancelGameInvitation — success
    // =========================================================================

    @Test
    void cancelGameInvitation_success_returnsCancelGameInvitationResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubConversionService();

        GameInvitation invitation = buildInvitation(10L, 1L, 1L, 2L);
        invitation.setStatus(GameInvitationStatus.CANCELLED);
        when(gameInvitationService.cancelInvitation(eq(10L), eq(principal))).thenReturn(invitation);

        graphQlTester
                .document("""
                        mutation {
                          cancelGameInvitation(input: { invitationId: 10 }) {
                            __typename
                            ... on CancelGameInvitationResponse {
                              invitation {
                                id
                                status
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("cancelGameInvitation.__typename")
                .entity(String.class)
                .isEqualTo("CancelGameInvitationResponse")
                .path("cancelGameInvitation.invitation.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("cancelGameInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("CANCELLED");
    }

    // =========================================================================
    // Mutation: cancelGameInvitation — invalid status
    // =========================================================================

    @Test
    void cancelGameInvitation_invalidStatus_returnsInvalidInvitationStatusError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        when(gameInvitationService.cancelInvitation(eq(10L), eq(principal)))
                .thenThrow(new InvalidInvitationStatusException(GameInvitationStatus.ACCEPTED));

        graphQlTester
                .document("""
                        mutation {
                          cancelGameInvitation(input: { invitationId: 10 }) {
                            __typename
                            ... on InvalidInvitationStatusError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("cancelGameInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InvalidInvitationStatusError");
    }

    // =========================================================================
    // SchemaMapping: Game.invitations — viewer is manager, returns paginated invitations
    // =========================================================================

    @Test
    void invitations_viewerIsManager_returnsPaginatedInvitations() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubConversionService();

        GameGraphQLDto gameDto = buildGameDto(1L);
        stubGameQuery(1L, principal, gameDto);

        GameInvitation invitation = buildInvitation(10L, 1L, 1L, 2L);
        Window<GameInvitation> invitationsWindow = Window.from(List.of(invitation), ScrollPosition::offset, false);

        when(gameMemberService.getViewerRole(eq(1L), eq(1L))).thenReturn(GameRole.OWNER);
        when(gameInvitationService.getGameInvitations(eq(1L), eq(null), any(Scrollable.class)))
                .thenReturn(invitationsWindow);

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            invitations(first: 10) {
                              edges {
                                node {
                                  id
                                  status
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.invitations.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("game.invitations.edges[0].node.status")
                .entity(String.class)
                .isEqualTo("PENDING");
    }

    // =========================================================================
    // SchemaMapping: Game.invitations — viewer is not manager, returns empty
    // =========================================================================

    @Test
    void invitations_viewerIsNotManager_returnsEmpty() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        GameGraphQLDto gameDto = buildGameDto(1L);
        stubGameQuery(1L, principal, gameDto);

        when(gameMemberService.getViewerRole(eq(1L), eq(1L))).thenReturn(null);

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            invitations(first: 10) {
                              edges {
                                node {
                                  id
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.invitations.edges")
                .entityList(Object.class)
                .hasSize(0);
    }

    // =========================================================================
    // BatchMapping: Game.viewerInvitation — returns viewer's invitation when present
    // =========================================================================

    @Test
    void viewerInvitation_present_returnsInvitation() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubConversionService();

        GameGraphQLDto gameDto = buildGameDto(1L);
        stubGameQuery(1L, principal, gameDto);

        GameInvitation invitation = buildInvitation(10L, 1L, 1L, 2L);
        when(gameInvitationService.getViewerInvitationsByGameIds(any(), eq(2L))).thenReturn(Map.of(1L, invitation));

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            viewerInvitation {
                              id
                              status
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.viewerInvitation.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("game.viewerInvitation.status")
                .entity(String.class)
                .isEqualTo("PENDING");
    }

    // =========================================================================
    // BatchMapping: Game.viewerInvitation — returns null when no invitation
    // =========================================================================

    @Test
    void viewerInvitation_absent_returnsNull() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        GameGraphQLDto gameDto = buildGameDto(1L);
        stubGameQuery(1L, principal, gameDto);

        when(gameInvitationService.getViewerInvitationsByGameIds(any(), eq(2L))).thenReturn(Map.of());

        graphQlTester.document("""
                        query {
                          game(id: 1) {
                            viewerInvitation {
                              id
                            }
                          }
                        }
                        """).execute().path("game.viewerInvitation").valueIsNull();
    }
}
