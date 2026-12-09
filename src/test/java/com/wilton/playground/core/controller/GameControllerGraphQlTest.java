package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameFilterInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.exception.InsufficientGameRoleException;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameShareTokenRow;
import com.wilton.playground.core.security.ShareTokens;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameCapabilityService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(GameController.class)
class GameControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameLifecycleService gameLifecycleService;

    @MockitoBean
    private GameCapabilityService gameCapabilityService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private FollowingActivityFeedService followingActivityFeedService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @MockitoBean
    private GameRepository gameRepository;

    @Test
    void game_returnsGame() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(1L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(gameService.getGameStrict(eq(1L), eq(principal), isNull())).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(dto);

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            id
                            sportType
                            gameStatus
                            visibility
                            statEntryMode
                          }
                        }
                        """)
                .execute()
                .path("game.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("game.sportType")
                .entity(String.class)
                .isEqualTo("BASKETBALL")
                .path("game.gameStatus")
                .entity(String.class)
                .isEqualTo("SCHEDULED");
    }

    @Test
    void game_withToken_passesItToTheService_marksTheDto() {
        var principal = TestConstants.principal(9L);
        setAuthentication(principal);
        Game linked = loggedGame(1L, "link-token-one");
        Game unlinked = loggedGame(2L, "link-token-two");
        GameGraphQLDto linkedDto = gameDto(1L);
        GameGraphQLDto unlinkedDto = gameDto(2L);
        when(gameService.getGameStrict(eq(1L), eq(principal), eq("link-token-one")))
                .thenReturn(linked);
        when(gameService.getGameStrict(eq(2L), eq(principal), eq("not-the-token")))
                .thenReturn(unlinked);
        when(gameGraphQLDtoFactory.create(linked)).thenReturn(linkedDto);
        when(gameGraphQLDtoFactory.create(unlinked)).thenReturn(unlinkedDto);

        graphQlTester
                .document("query { game(id: 1, token: \"link-token-one\") { id } }")
                .execute()
                .path("game.id")
                .entity(String.class)
                .isEqualTo("1");
        graphQlTester
                .document("query { game(id: 2, token: \"not-the-token\") { id } }")
                .execute()
                .path("game.id")
                .entity(String.class)
                .isEqualTo("2");

        assertThat(linkedDto.isLinkAuthorized()).isTrue();
        assertThat(unlinkedDto.isLinkAuthorized()).isFalse();
    }

    @Test
    void game_tokenNeverAppearsInAnErrorMessage() {
        var principal = TestConstants.principal(9L);
        setAuthentication(principal);
        when(gameService.getGameStrict(eq(1L), eq(principal), eq("presented-link-token")))
                .thenThrow(new AccessDeniedException("User cannot READ on game"));

        graphQlTester
                .document("query { game(id: 1, token: \"presented-link-token\") { id } }")
                .execute()
                .errors()
                .satisfy(errors -> {
                    assertThat(errors).hasSize(1);
                    assertThat(errors.getFirst().getErrorType()).isEqualTo(ErrorType.FORBIDDEN);
                    assertThat(errors.getFirst().getMessage())
                            .isEqualTo("You do not have permission to access this resource.");
                })
                .path("game")
                .valueIsNull();
    }

    @Nested
    class LinkGrantAndShareToken {

        private static final ParameterizedTypeReference<Map<String, Object>> NODE =
                new ParameterizedTypeReference<>() {};

        private final PlaygroundPrincipal viewer = TestConstants.principal(9L);
        private final List<GameGraphQLDto> created = new ArrayList<>();

        @BeforeEach
        void buildDtosFromGames() {
            when(gameGraphQLDtoFactory.create(any())).thenAnswer(inv -> dtoOf(inv.getArgument(0)));
            when(gameGraphQLDtoFactory.createMap(any())).thenAnswer(inv -> {
                Map<Long, GameGraphQLDto> byId = new HashMap<>();
                for (Game game : inv.<Collection<Game>>getArgument(0)) {
                    byId.put(game.getId(), dtoOf(game));
                }
                return byId;
            });
            when(conversionService.convert(any(), eq(QueryGameRequest.class))).thenAnswer(inv -> {
                GameFilterInputGraphQLDto input = inv.getArgument(0);
                QueryGameRequest request = new QueryGameRequest();
                request.setUserId(input.userId());
                request.setMyGames(input.myGames());
                return request;
            });
        }

        @Test
        void games_userIdList_secondStepGrantsTheFirstStepIds_andMarksThem() {
            setAuthentication(viewer);
            stubGames(true, loggedGame(10L, ShareTokens.newToken()), plannedGame(11L));

            List<String> ids = graphQlTester
                    .document("query { games(input: { userId: 5 }) { edges { node { id } } } }")
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .get();

            assertThat(ids).containsExactly("10", "11");
            verify(gameService)
                    .getGames(eq(Set.of(10L, 11L)), any(Scrollable.class), eq(viewer), any(), eq(Set.of(10L, 11L)));
            assertThat(created)
                    .hasSize(2)
                    .allSatisfy(dto -> assertThat(dto.isLinkAuthorized()).isTrue());
        }

        @Test
        void games_myGames_secondStepGrantsNothing() {
            setAuthentication(viewer);
            stubGames(false, loggedGame(10L, ShareTokens.newToken()), plannedGame(11L));

            graphQlTester
                    .document("query { games(input: { myGames: true }) { edges { node { id } } } }")
                    .execute()
                    .path("games.edges[*].node.id")
                    .entityList(String.class)
                    .containsExactly("10", "11");

            verify(gameService).getGames(eq(Set.of(10L, 11L)), any(Scrollable.class), eq(viewer), any(), eq(Set.of()));
            assertThat(created)
                    .hasSize(2)
                    .allSatisfy(dto -> assertThat(dto.isLinkAuthorized()).isFalse());
        }

        @Test
        void shareToken_markedDto_returnsToken_unmarkedNonMember_null_plannedGame_null() {
            setAuthentication(viewer);
            String markedToken = ShareTokens.newToken();
            String unmarkedToken = ShareTokens.newToken();
            when(gameService.getGameStrict(eq(1L), eq(viewer), eq(markedToken)))
                    .thenReturn(loggedGame(1L, markedToken));
            when(gameService.getGameStrict(eq(2L), eq(viewer), isNull())).thenReturn(loggedGame(2L, unmarkedToken));
            when(gameService.getGameStrict(eq(3L), eq(viewer), isNull())).thenReturn(plannedGame(3L));
            when(gameRepository.findMemberGameIds(any(), any())).thenReturn(List.of());
            when(gameRepository.findPublicShareTokenRowsByIdIn(any()))
                    .thenReturn(List.of(tokenRow(1L, markedToken), tokenRow(2L, unmarkedToken)));

            GraphQlTester.Response response =
                    graphQlTester.document("""
                            query($token: String) {
                              marked: game(id: 1, token: $token) { shareToken }
                              unmarked: game(id: 2) { shareToken }
                              planned: game(id: 3) { shareToken }
                            }
                            """).variable("token", markedToken).execute();

            assertThat(markedToken.equals(shareTokenOf(response, "marked"))).isTrue();
            assertThat(hasNullShareToken(response, "unmarked")).isTrue();
            assertThat(hasNullShareToken(response, "planned")).isTrue();
            verify(gameRepository).findMemberGameIds(Set.of(2L), 9L);
            verify(gameRepository).findPublicShareTokenRowsByIdIn(Set.of(1L));
        }

        @Test
        void shareToken_privateLoggedGame_nullEvenForAMember() {
            setAuthentication(viewer);
            String token = ShareTokens.newToken();
            Game withToken = loggedGame(4L, token);
            withToken.setVisibility(GameVisibility.PRIVATE);
            Game withoutToken = loggedGame(5L, ShareTokens.newToken());
            withoutToken.setVisibility(GameVisibility.PRIVATE);
            when(gameService.getGameStrict(eq(4L), eq(viewer), eq(token))).thenReturn(withToken);
            when(gameService.getGameStrict(eq(5L), eq(viewer), isNull())).thenReturn(withoutToken);
            when(gameRepository.findMemberGameIds(any(), any())).thenReturn(List.of(4L, 5L));

            GraphQlTester.Response response =
                    graphQlTester.document("""
                            query($token: String) {
                              withToken: game(id: 4, token: $token) { shareToken }
                              withoutToken: game(id: 5) { shareToken }
                            }
                            """).variable("token", token).execute();

            assertThat(hasNullShareToken(response, "withToken")).isTrue();
            assertThat(hasNullShareToken(response, "withoutToken")).isTrue();
            verifyNoInteractions(gameRepository);
        }

        @Test
        void shareToken_anonymousUnmarked_null_runsNoMembershipQuery() {
            SecurityContextHolder.getContext()
                    .setAuthentication(new AnonymousAuthenticationToken(
                            "anonymous", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
            when(gameService.getGameStrict(eq(2L), any(), isNull())).thenReturn(loggedGame(2L, ShareTokens.newToken()));

            GraphQlTester.Response response = graphQlTester
                    .document("query { unmarked: game(id: 2) { shareToken } }")
                    .execute();

            assertThat(hasNullShareToken(response, "unmarked")).isTrue();
            verifyNoInteractions(gameRepository);
        }

        @Test
        void shareToken_anonymousPrincipalObject_unmarked_null_runsNoMembershipQuery() {
            setAuthentication(SecurityUtil.getAnonymousUser());
            when(gameService.getGameStrict(eq(2L), any(), isNull())).thenReturn(loggedGame(2L, ShareTokens.newToken()));

            GraphQlTester.Response response = graphQlTester
                    .document("query { unmarked: game(id: 2) { shareToken } }")
                    .execute();

            assertThat(hasNullShareToken(response, "unmarked")).isTrue();
            verifyNoInteractions(gameRepository);
        }

        @Test
        void shareToken_publicDto_butNoPublicRowInTheDatabase_null() {
            setAuthentication(viewer);
            when(gameService.getGameStrict(eq(1L), eq(viewer), isNull()))
                    .thenReturn(loggedGame(1L, ShareTokens.newToken()));
            when(gameRepository.findMemberGameIds(any(), any())).thenReturn(List.of(1L));
            when(gameRepository.findPublicShareTokenRowsByIdIn(any())).thenReturn(List.of());

            GraphQlTester.Response response = graphQlTester
                    .document("query { member: game(id: 1) { shareToken } }")
                    .execute();

            assertThat(hasNullShareToken(response, "member")).isTrue();
            verify(gameRepository).findPublicShareTokenRowsByIdIn(Set.of(1L));
        }

        @Test
        void shareToken_noLoggedDtos_runsNoQuery() {
            setAuthentication(viewer);
            when(gameService.getGameStrict(eq(3L), eq(viewer), isNull())).thenReturn(plannedGame(3L));
            stubGames(true, plannedGame(11L));

            GraphQlTester.Response response = graphQlTester.document("""
                            query {
                              planned: game(id: 3) { shareToken }
                              games(input: { userId: 5 }) { edges { node { shareToken } } }
                            }
                            """).execute();

            assertThat(hasNullShareToken(response, "planned")).isTrue();
            assertThat(hasNullShareToken(response, "games.edges[0].node")).isTrue();
            verifyNoInteractions(gameRepository);
        }

        @Test
        void sameGameMarkedAndUnmarkedInOneRequest_tokenOnlyOnTheMarkedNode() {
            setAuthentication(viewer);
            String token = ShareTokens.newToken();
            stubGames(true, loggedGame(1L, token));
            when(gameService.isLinkScoped(argThat(request -> request.getUserId() == null), eq(viewer)))
                    .thenReturn(false);
            when(gameRepository.findMemberGameIds(any(), any())).thenReturn(List.of());
            when(gameRepository.findPublicShareTokenRowsByIdIn(any())).thenReturn(List.of(tokenRow(1L, token)));

            GraphQlTester.Response response = graphQlTester.document("""
                            query {
                              list: games(input: { userId: 5 }) { edges { node { id shareToken } } }
                              discover: games(input: {}) { edges { node { id shareToken } } }
                            }
                            """).execute();

            assertThat(created).hasSize(2);
            assertThat(created.get(0)).isNotSameAs(created.get(1));
            assertThat(token.equals(shareTokenOf(response, "list.edges[0].node")))
                    .isTrue();
            assertThat(hasNullShareToken(response, "discover.edges[0].node")).isTrue();
        }

        private void stubGames(boolean linkScoped, Game... games) {
            List<GameSearchResult> results = new ArrayList<>();
            for (Game game : games) {
                results.add(new GameSearchResult(game.getId(), game.getStartDate(), null));
            }
            when(gameService.isLinkScoped(any(), eq(viewer))).thenReturn(linkScoped);
            when(gameService.getGames(any(QueryGameRequest.class), any(), any(), eq(viewer), any()))
                    .thenReturn(Window.from(results, index -> ScrollPosition.keyset(), false));
            when(gameService.getGames(anySet(), any(Scrollable.class), eq(viewer), any(), anySet()))
                    .thenReturn(Window.from(List.of(games), index -> ScrollPosition.keyset(), false));
        }

        private GameGraphQLDto dtoOf(Game game) {
            GameGraphQLDto dto = gameDto(game.getId());
            dto.setVisibility(game.getVisibility());
            dto.setOrigin(game.getOrigin());
            created.add(dto);
            return dto;
        }

        private static Game plannedGame(Long id) {
            Game game = loggedGame(id, null);
            game.setOrigin(GameOrigin.PLANNED);
            return game;
        }

        private static GameShareTokenRow tokenRow(Long id, String token) {
            return new GameShareTokenRow() {
                @Override
                public Long getId() {
                    return id;
                }

                @Override
                public String getShareToken() {
                    return token;
                }
            };
        }

        private static Object shareTokenOf(GraphQlTester.Response response, String path) {
            return response.path(path).entity(NODE).get().get("shareToken");
        }

        private static boolean hasNullShareToken(GraphQlTester.Response response, String path) {
            Map<String, Object> node = response.path(path).entity(NODE).get();
            return node.containsKey("shareToken") && node.get("shareToken") == null;
        }
    }

    private static Game loggedGame(Long id, String shareToken) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.TENNIS);
        game.setGameStatus(GameStatus.COMPLETE);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setOrigin(GameOrigin.LOGGED);
        game.setShareToken(shareToken);
        return game;
    }

    private static GameGraphQLDto gameDto(Long id) {
        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(id);
        dto.setSportType(SportType.TENNIS);
        dto.setGameStatus(GameStatus.COMPLETE);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setStatEntryMode(StatEntryMode.OPEN);
        return dto;
    }

    @Test
    void games_returnsPaginatedResults() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(10L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(10L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        GameSearchResult searchResult = new GameSearchResult(10L, Instant.parse("2026-03-09T10:00:00Z"), null);
        Window<GameSearchResult> searchWindow =
                Window.from(List.of(searchResult), index -> ScrollPosition.keyset(), false);
        Window<Game> gamesWindow = Window.from(List.of(game), index -> ScrollPosition.keyset(), false);

        when(conversionService.convert(any(), eq(QueryGameRequest.class))).thenReturn(new QueryGameRequest());
        when(gameService.getGames(any(QueryGameRequest.class), any(), any(), eq(principal), any()))
                .thenReturn(searchWindow);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any(), any(Set.class)))
                .thenReturn(gamesWindow);
        when(gameGraphQLDtoFactory.createMap(any())).thenReturn(Map.of(10L, dto));

        graphQlTester
                .document("""
                        query {
                          games(input: { sportType: BASKETBALL }, first: 10) {
                            edges {
                              node {
                                id
                                sportType
                              }
                            }
                            pageInfo {
                              hasNextPage
                              hasPreviousPage
                            }
                          }
                        }
                        """)
                .execute()
                .path("games.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("games.edges[0].node.sportType")
                .entity(String.class)
                .isEqualTo("BASKETBALL")
                .path("games.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    @Test
    void games_withNearLocation_edgeHasDistance() {
        var principal = TestConstants.principal(100L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(11L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(11L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setStatEntryMode(StatEntryMode.OPEN);
        dto.setDistance(500.0);

        GameSearchResult searchResult = new GameSearchResult(11L, Instant.parse("2026-03-09T10:00:00Z"), 500.0);
        Window<GameSearchResult> searchWindow =
                Window.from(List.of(searchResult), index -> ScrollPosition.keyset(), false);
        Window<Game> gamesWindow = Window.from(List.of(game), index -> ScrollPosition.keyset(), false);

        when(conversionService.convert(any(), eq(QueryGameRequest.class))).thenReturn(new QueryGameRequest());
        when(gameService.getGames(any(QueryGameRequest.class), any(), any(), eq(principal), any()))
                .thenReturn(searchWindow);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any(), any(Set.class)))
                .thenReturn(gamesWindow);
        when(gameGraphQLDtoFactory.createMap(any())).thenReturn(Map.of(11L, dto));

        graphQlTester
                .document("""
                        query {
                          games(
                            input: { nearLocation: { latitude: 40.7, longitude: -74.0, radiusMeters: 1000 } },
                            first: 10
                          ) {
                            edges {
                              distance
                              node {
                                id
                                sportType
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("games.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("11")
                .path("games.edges[0].distance")
                .entity(Double.class)
                .isEqualTo(500.0);
    }

    @Test
    void games_withoutNearLocation_edgeDistanceIsNull() {
        var principal = TestConstants.principal(101L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(12L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(12L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        GameSearchResult searchResult = new GameSearchResult(12L, Instant.parse("2026-03-09T10:00:00Z"), null);
        Window<GameSearchResult> searchWindow =
                Window.from(List.of(searchResult), index -> ScrollPosition.keyset(), false);
        Window<Game> gamesWindow = Window.from(List.of(game), index -> ScrollPosition.keyset(), false);

        when(conversionService.convert(any(), eq(QueryGameRequest.class))).thenReturn(new QueryGameRequest());
        when(gameService.getGames(any(QueryGameRequest.class), any(), any(), eq(principal), any()))
                .thenReturn(searchWindow);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any(), any(Set.class)))
                .thenReturn(gamesWindow);
        when(gameGraphQLDtoFactory.createMap(any())).thenReturn(Map.of(12L, dto));

        graphQlTester
                .document("""
                        query {
                          games(input: { sportType: BASKETBALL }, first: 10) {
                            edges {
                              distance
                              node {
                                id
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("games.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("12")
                .path("games.edges[0].distance")
                .valueIsNull();
    }

    @Nested
    class GamesValidation {

        @Test
        void games_distanceSortWithoutNearLocation_returnsError() {
            var principal = TestConstants.principal(102L);
            setAuthentication(principal);

            graphQlTester.document("""
                            query {
                              games(
                                input: { sportType: BASKETBALL },
                                sort: [{ field: DISTANCE, direction: ASC }],
                                first: 10
                              ) {
                                edges {
                                  node { id }
                                }
                              }
                            }
                            """).execute().errors().satisfy(errors -> {
                assertThat(errors).isNotEmpty();
                assertThat(errors).anyMatch(e -> e.getMessage().contains("DISTANCE sort requires nearLocation"));
            });
        }

        @Test
        void games_nearLocationInvalidLatitude_returnsError() {
            var principal = TestConstants.principal(103L);
            setAuthentication(principal);

            graphQlTester.document("""
                            query {
                              games(
                                input: { nearLocation: { latitude: 91.0, longitude: 0.0, radiusMeters: 500 } },
                                first: 10
                              ) {
                                edges {
                                  node { id }
                                }
                              }
                            }
                            """).execute().errors().satisfy(errors -> {
                assertThat(errors).isNotEmpty();
                assertThat(errors).anyMatch(e -> e.getMessage().contains("Latitude must be between -90 and 90"));
            });
        }

        @Test
        void games_nearLocationInvalidRadius_returnsError() {
            var principal = TestConstants.principal(104L);
            setAuthentication(principal);

            graphQlTester.document("""
                            query {
                              games(
                                input: { nearLocation: { latitude: 40.7, longitude: -74.0, radiusMeters: 100 } },
                                first: 10
                              ) {
                                edges {
                                  node { id }
                                }
                              }
                            }
                            """).execute().errors().satisfy(errors -> {
                assertThat(errors).isNotEmpty();
                assertThat(errors)
                        .anyMatch(e -> e.getMessage().contains("Radius must be between 160 and 160934 meters"));
            });
        }
    }

    @Test
    void createGame_returnsResponse() {
        var principal = TestConstants.principal(3L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(20L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(20L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(conversionService.convert(any(), eq(CreateGameRequest.class))).thenReturn(new CreateGameRequest());
        when(gameService.createGame(any(CreateGameRequest.class), eq(principal)))
                .thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(dto);

        graphQlTester
                .document("""
                        mutation {
                          createGame(input: {
                            basketball: {
                              startDate: "2026-03-09T10:00:00Z"
                              metadata: { format: FIVE_ON_FIVE }
                            }
                          }) {
                            ... on CreateGameResponse {
                              game {
                                id
                                sportType
                                gameStatus
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .isEqualTo("20")
                .path("createGame.game.sportType")
                .entity(String.class)
                .isEqualTo("BASKETBALL")
                .path("createGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("SCHEDULED");
    }

    @Test
    void createGame_returnsError_invalidSportConfig() {
        var principal = TestConstants.principal(4L);
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(CreateGameRequest.class))).thenReturn(new CreateGameRequest());
        when(gameService.createGame(any(CreateGameRequest.class), eq(principal)))
                .thenThrow(new IllegalArgumentException("Invalid sport configuration"));

        graphQlTester
                .document("""
                        mutation {
                          createGame(input: {
                            basketball: {
                              startDate: "2026-03-09T10:00:00Z"
                              metadata: { format: FIVE_ON_FIVE }
                            }
                          }) {
                            ... on InvalidSportConfigError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("createGame.message")
                .entity(String.class)
                .isEqualTo("Invalid sport configuration");
    }

    @Test
    void updateGame_returnsResponse() {
        var principal = TestConstants.principal(5L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(30L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(30L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setStatEntryMode(StatEntryMode.OPEN);
        dto.setDescription("Updated description");

        when(conversionService.convert(any(), eq(UpdateGameRequest.class))).thenReturn(new UpdateGameRequest());
        when(gameService.updateGame(any(UpdateGameRequest.class), eq(principal)))
                .thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(dto);

        graphQlTester
                .document("""
                        mutation {
                          updateGame(input: { id: 30, description: "Updated description" }) {
                            ... on UpdateGameResponse {
                              game {
                                id
                                sportType
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("updateGame.game.id")
                .entity(String.class)
                .isEqualTo("30")
                .path("updateGame.game.sportType")
                .entity(String.class)
                .isEqualTo("BASKETBALL");
    }

    @Test
    void updateGame_returnsError_gameNotFound() {
        var principal = TestConstants.principal(6L);
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(UpdateGameRequest.class))).thenReturn(new UpdateGameRequest());
        when(gameService.updateGame(any(UpdateGameRequest.class), eq(principal)))
                .thenThrow(new ResourceNotFoundException("game", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          updateGame(input: { id: 99 }) {
                            ... on GameNotFoundError {
                              message
                              gameId
                            }
                          }
                        }
                        """)
                .execute()
                .path("updateGame.message")
                .entity(String.class)
                .matches(msg -> msg.contains("game"))
                .path("updateGame.gameId")
                .entity(String.class)
                .isEqualTo("99");
    }

    @Test
    void updateGame_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(6L);
        setAuthentication(principal);
        when(conversionService.convert(any(), eq(UpdateGameRequest.class))).thenReturn(new UpdateGameRequest());
        when(gameService.updateGame(any(UpdateGameRequest.class), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError("updateGame(input: { id: 7 })", "updateGame");
    }

    @Test
    void updateGame_invalidInput_mapsToInvalidInputError() {
        var principal = TestConstants.principal(6L);
        setAuthentication(principal);
        when(conversionService.convert(any(), eq(UpdateGameRequest.class))).thenReturn(new UpdateGameRequest());
        when(gameService.updateGame(any(UpdateGameRequest.class), eq(principal)))
                .thenThrow(new InvalidInputException("startDate", "START_NOT_EDITABLE"));

        graphQlTester
                .document("""
                        mutation {
                          updateGame(input: { id: 7, startDate: "2026-01-01T00:00:00Z" }) {
                            __typename
                            ... on InvalidInputError { message field code }
                          }
                        }
                        """)
                .execute()
                .path("updateGame.__typename")
                .entity(String.class)
                .isEqualTo("InvalidInputError")
                .path("updateGame.field")
                .entity(String.class)
                .isEqualTo("startDate")
                .path("updateGame.code")
                .entity(String.class)
                .isEqualTo("START_NOT_EDITABLE")
                .path("updateGame.message")
                .entity(String.class)
                .isEqualTo("The date of this game can't be changed here.");
    }

    @Test
    void updateGame_nullNotAllowed_staysATopLevelBadRequest() {
        var principal = TestConstants.principal(6L);
        setAuthentication(principal);
        when(conversionService.convert(any(), eq(UpdateGameRequest.class))).thenReturn(new UpdateGameRequest());
        when(gameService.updateGame(any(UpdateGameRequest.class), eq(principal)))
                .thenThrow(new InvalidInputException("startDate", "NULL_NOT_ALLOWED"));

        var response = graphQlTester.document("""
                        mutation {
                          updateGame(input: { id: 7, startDate: null }) {
                            __typename
                          }
                        }
                        """).execute();

        response.errors()
                .expect(error -> error.getErrorType() == ErrorType.BAD_REQUEST
                        && "NULL_NOT_ALLOWED".equals(error.getExtensions().get("code")))
                .verify();
        response.path("updateGame").pathDoesNotExist();
    }

    @Test
    void deleteGame_returnsResponse() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);

        graphQlTester
                .document("""
                        mutation {
                          deleteGame(input: { id: 40 }) {
                            ... on DeleteGameResponse {
                              id
                            }
                          }
                        }
                        """)
                .execute()
                .path("deleteGame.id")
                .entity(String.class)
                .isEqualTo("40");
    }

    @Test
    void deleteGame_returnsError_gameNotFound() {
        var principal = TestConstants.principal(8L);
        setAuthentication(principal);

        when(gameService.deleteGame(eq(99L), eq(principal)))
                .thenThrow(new ResourceNotFoundException("game", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          deleteGame(input: { id: 99 }) {
                            ... on GameNotFoundError {
                              message
                              gameId
                            }
                          }
                        }
                        """)
                .execute()
                .path("deleteGame.message")
                .entity(String.class)
                .matches(msg -> msg.contains("game"))
                .path("deleteGame.gameId")
                .entity(String.class)
                .isEqualTo("99");
    }

    @Test
    void deleteGame_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(8L);
        setAuthentication(principal);
        when(gameService.deleteGame(eq(7L), eq(principal))).thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError("deleteGame(input: { id: 7 })", "deleteGame");
    }

    @Test
    void startGame_returnsResponse() {
        var principal = TestConstants.principal(9L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(50L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.IN_PROGRESS);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(50L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.IN_PROGRESS);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(gameLifecycleService.startGame(eq(50L), any(Instant.class), eq(principal)))
                .thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(dto);

        graphQlTester
                .document("""
                        mutation {
                          startGame(input: { id: 50 }) {
                            ... on StartGameResponse {
                              game {
                                id
                                gameStatus
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("startGame.game.id")
                .entity(String.class)
                .isEqualTo("50")
                .path("startGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("IN_PROGRESS");
    }

    @Test
    void startGame_returnsError_invalidTransition() {
        var principal = TestConstants.principal(10L);
        setAuthentication(principal);

        when(gameLifecycleService.startGame(eq(60L), any(Instant.class), eq(principal)))
                .thenThrow(new InvalidGameStatusTransitionException(GameStatus.COMPLETE));

        graphQlTester
                .document("""
                        mutation {
                          startGame(input: { id: 60 }) {
                            ... on InvalidGameStatusTransitionError {
                              message
                              currentStatus
                            }
                          }
                        }
                        """)
                .execute()
                .path("startGame.message")
                .entity(String.class)
                .matches(msg -> msg.contains("COMPLETE"))
                .path("startGame.currentStatus")
                .entity(String.class)
                .isEqualTo("COMPLETE");
    }

    @Test
    void endGame_returnsResponse() {
        var principal = TestConstants.principal(11L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(70L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.COMPLETE);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setEndDate(Instant.parse("2026-03-09T12:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(70L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.COMPLETE);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setEndDate(Instant.parse("2026-03-09T12:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(gameLifecycleService.endGame(eq(70L), any(Instant.class), eq(principal)))
                .thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(dto);

        graphQlTester
                .document("""
                        mutation {
                          endGame(input: { id: 70, endDate: "2026-03-09T12:00:00Z" }) {
                            ... on EndGameResponse {
                              game {
                                id
                                gameStatus
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("endGame.game.id")
                .entity(String.class)
                .isEqualTo("70")
                .path("endGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("COMPLETE");
    }

    @Test
    void finalizeGameResults_returnsResponse() {
        var principal = TestConstants.principal(12L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(80L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.FINALIZED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(80L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.FINALIZED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(gameLifecycleService.finalizeGameResults(eq(80L), eq(principal))).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(dto);

        graphQlTester
                .document("""
                        mutation {
                          finalizeGameResults(input: { id: 80 }) {
                            ... on FinalizeGameResultsResponse {
                              game {
                                id
                                gameStatus
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("finalizeGameResults.game.id")
                .entity(String.class)
                .isEqualTo("80")
                .path("finalizeGameResults.game.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED");
    }

    @Test
    void unfinalizeGameResults_returnsResponse() {
        var principal = TestConstants.principal(13L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(90L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.COMPLETE);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(90L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.COMPLETE);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(gameLifecycleService.unfinalizeGameResults(eq(90L), eq(principal))).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(dto);

        graphQlTester
                .document("""
                        mutation {
                          unfinalizeGameResults(input: { id: 90 }) {
                            ... on UnfinalizeGameResultsResponse {
                              game {
                                id
                                gameStatus
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("unfinalizeGameResults.game.id")
                .entity(String.class)
                .isEqualTo("90")
                .path("unfinalizeGameResults.game.gameStatus")
                .entity(String.class)
                .isEqualTo("COMPLETE");
    }

    @Test
    void startGame_readOnly_returnsGameReadOnlyError() {
        setAuthentication(TestConstants.principal(15L));
        when(gameLifecycleService.startGame(eq(7L), any(Instant.class), any()))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError("startGame(input: { id: 7 })", "startGame");
    }

    @Test
    void endGame_readOnly_returnsGameReadOnlyError() {
        setAuthentication(TestConstants.principal(15L));
        when(gameLifecycleService.endGame(eq(7L), any(Instant.class), any())).thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError("endGame(input: { id: 7 })", "endGame");
    }

    @Test
    void finalizeGameResults_readOnly_returnsGameReadOnlyError() {
        setAuthentication(TestConstants.principal(15L));
        when(gameLifecycleService.finalizeGameResults(eq(7L), any())).thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError("finalizeGameResults(input: { id: 7 })", "finalizeGameResults");
    }

    @Test
    void unfinalizeGameResults_readOnly_returnsGameReadOnlyError() {
        setAuthentication(TestConstants.principal(15L));
        when(gameLifecycleService.unfinalizeGameResults(eq(7L), any())).thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError("unfinalizeGameResults(input: { id: 7 })", "unfinalizeGameResults");
    }

    @Test
    void cancelGame_readOnly_returnsGameReadOnlyError() {
        setAuthentication(TestConstants.principal(15L));
        when(gameLifecycleService.cancelGame(eq(7L), any(), any())).thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError("cancelGame(input: { gameId: \"7\" })", "cancelGame");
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

    @Nested
    class CancelGame {

        private static final String CANCEL_GAME = """
                mutation {
                  cancelGame(input: { gameId: "5", reason: "rain" }) {
                    __typename
                    ... on CancelGameResponse { game { id gameStatus } }
                    ... on GameNotFoundError { message gameId }
                    ... on InsufficientGameRoleError { message gameId }
                    ... on InvalidGameStatusTransitionError { message currentStatus }
                  }
                }
                """;

        @Test
        void cancelGame_success_returnsCancelGameResponse() {
            var principal = TestConstants.principal(14L);
            setAuthentication(principal);

            Game game = new Game();
            game.setId(5L);
            game.setGameStatus(GameStatus.CANCELLED);
            GameGraphQLDto dto = new GameGraphQLDto();
            dto.setId(5L);
            dto.setSportType(SportType.BASKETBALL);
            dto.setGameStatus(GameStatus.CANCELLED);
            dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
            dto.setVisibility(GameVisibility.PUBLIC);
            dto.setStatEntryMode(StatEntryMode.OPEN);

            when(gameLifecycleService.cancelGame(eq(5L), eq("rain"), eq(principal)))
                    .thenReturn(game);
            when(gameGraphQLDtoFactory.create(game)).thenReturn(dto);

            graphQlTester
                    .document(CANCEL_GAME)
                    .execute()
                    .path("cancelGame.__typename")
                    .entity(String.class)
                    .isEqualTo("CancelGameResponse")
                    .path("cancelGame.game.id")
                    .entity(String.class)
                    .isEqualTo("5")
                    .path("cancelGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("CANCELLED");
        }

        @Test
        void cancelGame_gameNotFound_returnsGameNotFoundError() {
            setAuthentication(TestConstants.principal(14L));
            when(gameLifecycleService.cancelGame(eq(5L), any(), any())).thenThrow(new GameNotFoundException(5L));

            graphQlTester
                    .document(CANCEL_GAME)
                    .execute()
                    .path("cancelGame.__typename")
                    .entity(String.class)
                    .isEqualTo("GameNotFoundError")
                    .path("cancelGame.gameId")
                    .entity(String.class)
                    .isEqualTo("5");
        }

        @Test
        void cancelGame_insufficientRole_returnsInsufficientGameRoleError() {
            setAuthentication(TestConstants.principal(14L));
            when(gameLifecycleService.cancelGame(eq(5L), any(), any()))
                    .thenThrow(new InsufficientGameRoleException(5L));

            graphQlTester
                    .document(CANCEL_GAME)
                    .execute()
                    .path("cancelGame.__typename")
                    .entity(String.class)
                    .isEqualTo("InsufficientGameRoleError")
                    .path("cancelGame.gameId")
                    .entity(String.class)
                    .isEqualTo("5");
        }

        @Test
        void cancelGame_notScheduled_returnsInvalidGameStatusTransitionError() {
            setAuthentication(TestConstants.principal(14L));
            when(gameLifecycleService.cancelGame(eq(5L), any(), any()))
                    .thenThrow(new InvalidGameStatusTransitionException(GameStatus.IN_PROGRESS));

            graphQlTester
                    .document(CANCEL_GAME)
                    .execute()
                    .path("cancelGame.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidGameStatusTransitionError")
                    .path("cancelGame.currentStatus")
                    .entity(String.class)
                    .isEqualTo("IN_PROGRESS");
        }

        @Test
        void cancelGame_reasonOver1000Chars_isTopLevelBadRequest() {
            setAuthentication(TestConstants.principal(14L));

            graphQlTester
                    .document("""
                            mutation {
                              cancelGame(input: { gameId: "5", reason: "%s" }) { __typename }
                            }
                            """.formatted("r".repeat(1001)))
                    .execute()
                    .errors()
                    .expect(error -> error.getErrorType() != null
                            && "BAD_REQUEST".equals(error.getErrorType().toString()))
                    .verify()
                    .path("cancelGame")
                    .pathDoesNotExist();
            verifyNoInteractions(gameLifecycleService);
        }

        @Test
        void cancelGame_anonymous_isTopLevelUnauthorized() {
            graphQlTester
                    .document(CANCEL_GAME)
                    .execute()
                    .errors()
                    .expect(error -> error.getErrorType() != null
                            && "UNAUTHORIZED".equals(error.getErrorType().toString()))
                    .verify()
                    .path("cancelGame")
                    .pathDoesNotExist();
            verifyNoInteractions(gameLifecycleService);
        }
    }
}
