package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMemberService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({GameMemberController.class, GameController.class})
class GameMemberControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private GameMemberService gameMemberService;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameLifecycleService gameLifecycleService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private FollowingActivityFeedService followingActivityFeedService;

    @MockitoBean
    private ConversionService conversionService;

    // =========================================================================
    // SchemaMapping: Game.members (paginated)
    // =========================================================================

    @Test
    void members_returnsPaginatedMembers() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(1L);
        gameDto.setSportType(SportType.BASKETBALL);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        gameDto.setVisibility(GameVisibility.PUBLIC);
        gameDto.setResultsFinalized(false);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);

        PlaygroundUser user = new PlaygroundUser();
        user.setId("user-2");

        GameMember member = new GameMember();
        member.setId(10L);
        member.setUser(user);
        member.setRole(GameRole.EDITOR);

        Window<GameMember> membersWindow = Window.from(List.of(member), ScrollPosition::offset, false);

        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameService.getGameStrict(eq(1L), eq(principal))).thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(gameDto);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);
        when(gameMemberService.getMembers(eq(1L), any(Scrollable.class))).thenReturn(membersWindow);
        when(gameMemberService.getMembersByGameIds(any(), eq("user-1"))).thenReturn(Map.of());

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            members(first: 10) {
                              edges {
                                node {
                                  id
                                  role
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.members.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("game.members.edges[0].node.role")
                .entity(String.class)
                .isEqualTo("EDITOR");
    }

    // =========================================================================
    // BatchMapping: Game.viewerGameRole
    // =========================================================================

    @Test
    void viewerGameRole_returnsRole() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(1L);
        gameDto.setSportType(SportType.BASKETBALL);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        gameDto.setVisibility(GameVisibility.PUBLIC);
        gameDto.setResultsFinalized(false);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);

        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameService.getGameStrict(eq(1L), eq(principal))).thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(gameDto);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);
        when(gameMemberService.getMembersByGameIds(any(), eq("user-1"))).thenReturn(Map.of(1L, GameRole.OWNER));

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            viewerGameRole
                          }
                        }
                        """)
                .execute()
                .path("game.viewerGameRole")
                .entity(String.class)
                .isEqualTo("OWNER");
    }

    // =========================================================================
    // Mutation: addGameEditor
    // =========================================================================

    @Test
    void addGameEditor_returnsResponse() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        PlaygroundUser user = new PlaygroundUser();
        user.setId("user-2");

        GameMember member = new GameMember();
        member.setId(20L);
        member.setUser(user);
        member.setRole(GameRole.EDITOR);

        when(gameMemberService.addEditor(eq(1L), eq("user-2"), eq(principal))).thenReturn(member);

        graphQlTester
                .document("""
                        mutation {
                          addGameEditor(input: { gameId: 1, userId: "user-2" }) {
                            ... on AddGameEditorResponse {
                              gameMember {
                                id
                                role
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("addGameEditor.gameMember.id")
                .entity(String.class)
                .isEqualTo("20")
                .path("addGameEditor.gameMember.role")
                .entity(String.class)
                .isEqualTo("EDITOR");
    }

    @Test
    void addGameEditor_returnsError_gameNotFound() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        when(gameMemberService.addEditor(eq(99L), eq("user-2"), eq(principal)))
                .thenThrow(new ResourceNotFoundException("game", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          addGameEditor(input: { gameId: 99, userId: "user-2" }) {
                            ... on GameNotFoundError {
                              message
                              gameId
                            }
                          }
                        }
                        """)
                .execute()
                .path("addGameEditor.message")
                .entity(String.class)
                .matches(msg -> msg.contains("game"))
                .path("addGameEditor.gameId")
                .entity(String.class)
                .isEqualTo("99");
    }

    // =========================================================================
    // Mutation: removeGameEditor
    // =========================================================================

    @Test
    void removeGameEditor_returnsResponse() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        PlaygroundUser user = new PlaygroundUser();
        user.setId("user-2");

        GameMember member = new GameMember();
        member.setId(30L);
        member.setUser(user);
        member.setRole(GameRole.EDITOR);

        when(gameMemberService.removeEditor(eq(1L), eq("user-2"), eq(principal)))
                .thenReturn(member);

        graphQlTester
                .document("""
                        mutation {
                          removeGameEditor(input: { gameId: 1, userId: "user-2" }) {
                            ... on RemoveGameEditorResponse {
                              id
                            }
                          }
                        }
                        """)
                .execute()
                .path("removeGameEditor.id")
                .entity(String.class)
                .isEqualTo("30");
    }

    // =========================================================================
    // Mutation: transferGameOwnership
    // =========================================================================

    @Test
    void transferGameOwnership_returnsResponse() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        PlaygroundUser user = new PlaygroundUser();
        user.setId("user-2");

        GameMember member = new GameMember();
        member.setId(40L);
        member.setUser(user);
        member.setRole(GameRole.OWNER);

        when(gameMemberService.transferOwnership(eq(1L), eq("user-2"), eq(principal)))
                .thenReturn(member);

        graphQlTester
                .document("""
                        mutation {
                          transferGameOwnership(input: { gameId: 1, userId: "user-2" }) {
                            ... on TransferGameOwnershipResponse {
                              gameMember {
                                id
                                role
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("transferGameOwnership.gameMember.id")
                .entity(String.class)
                .isEqualTo("40")
                .path("transferGameOwnership.gameMember.role")
                .entity(String.class)
                .isEqualTo("OWNER");
    }
}
