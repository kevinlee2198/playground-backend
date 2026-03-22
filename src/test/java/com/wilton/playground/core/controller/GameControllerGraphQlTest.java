package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(GameController.class)
class GameControllerGraphQlTest extends AbstractGraphQlTest {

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
    // Query: game
    // =========================================================================

    @Test
    void game_returnsGame() {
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

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(1L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setResultsFinalized(false);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(gameService.getGameStrict(eq(1L), eq(principal))).thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            id
                            sportType
                            gameStatus
                            visibility
                            resultsFinalized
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

    // =========================================================================
    // Query: games (paginated)
    // =========================================================================

    @Test
    void games_returnsPaginatedResults() {
        var principal = createPrincipal("user-2");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(10L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(10L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setResultsFinalized(false);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        GameSearchResult searchResult = new GameSearchResult(10L, Instant.parse("2026-03-09T10:00:00Z"), null);
        Window<GameSearchResult> searchWindow =
                Window.from(List.of(searchResult), index -> ScrollPosition.keyset(), false);
        Window<Game> gamesWindow = Window.from(List.of(game), index -> ScrollPosition.keyset(), false);

        when(conversionService.convert(any(), eq(QueryGameRequest.class))).thenReturn(new QueryGameRequest());
        when(gameService.getGames(any(QueryGameRequest.class), any(), any(), eq(principal), any()))
                .thenReturn(searchWindow);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gamesWindow);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);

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
        var principal = createPrincipal("user-near-1");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(11L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(11L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setResultsFinalized(false);
        dto.setStatEntryMode(StatEntryMode.OPEN);
        dto.setDistance(500.0);

        GameSearchResult searchResult = new GameSearchResult(11L, Instant.parse("2026-03-09T10:00:00Z"), 500.0);
        Window<GameSearchResult> searchWindow =
                Window.from(List.of(searchResult), index -> ScrollPosition.keyset(), false);
        Window<Game> gamesWindow = Window.from(List.of(game), index -> ScrollPosition.keyset(), false);

        when(conversionService.convert(any(), eq(QueryGameRequest.class))).thenReturn(new QueryGameRequest());
        when(gameService.getGames(any(QueryGameRequest.class), any(), any(), eq(principal), any()))
                .thenReturn(searchWindow);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gamesWindow);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);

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
        var principal = createPrincipal("user-near-2");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(12L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(12L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setResultsFinalized(false);
        dto.setStatEntryMode(StatEntryMode.OPEN);
        // distance is null — no nearLocation filter

        GameSearchResult searchResult = new GameSearchResult(12L, Instant.parse("2026-03-09T10:00:00Z"), null);
        Window<GameSearchResult> searchWindow =
                Window.from(List.of(searchResult), index -> ScrollPosition.keyset(), false);
        Window<Game> gamesWindow = Window.from(List.of(game), index -> ScrollPosition.keyset(), false);

        when(conversionService.convert(any(), eq(QueryGameRequest.class))).thenReturn(new QueryGameRequest());
        when(gameService.getGames(any(QueryGameRequest.class), any(), any(), eq(principal), any()))
                .thenReturn(searchWindow);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gamesWindow);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);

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
            var principal = createPrincipal("user-val-1");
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
            var principal = createPrincipal("user-val-2");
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
            var principal = createPrincipal("user-val-3");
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

    // =========================================================================
    // Mutation: createGame
    // =========================================================================

    @Test
    void createGame_returnsResponse() {
        var principal = createPrincipal("user-3");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(20L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(20L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setResultsFinalized(false);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(conversionService.convert(any(), eq(CreateGameRequest.class))).thenReturn(new CreateGameRequest());
        when(gameService.createGame(any(CreateGameRequest.class), eq(principal)))
                .thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);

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
        var principal = createPrincipal("user-4");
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

    // =========================================================================
    // Mutation: updateGame
    // =========================================================================

    @Test
    void updateGame_returnsResponse() {
        var principal = createPrincipal("user-5");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(30L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(30L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setResultsFinalized(false);
        dto.setStatEntryMode(StatEntryMode.OPEN);
        dto.setDescription("Updated description");

        when(conversionService.convert(any(), eq(UpdateGameRequest.class))).thenReturn(new UpdateGameRequest());
        when(gameService.updateGame(any(UpdateGameRequest.class), eq(principal)))
                .thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);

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
        var principal = createPrincipal("user-6");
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

    // =========================================================================
    // Mutation: deleteGame
    // =========================================================================

    @Test
    void deleteGame_returnsResponse() {
        var principal = createPrincipal("user-7");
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
        var principal = createPrincipal("user-8");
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

    // =========================================================================
    // Mutation: startGame
    // =========================================================================

    @Test
    void startGame_returnsResponse() {
        var principal = createPrincipal("user-9");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(50L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.IN_PROGRESS);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(50L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.IN_PROGRESS);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setResultsFinalized(false);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(gameLifecycleService.startGame(eq(50L), any(Instant.class), eq(principal)))
                .thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);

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
        var principal = createPrincipal("user-10");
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

    // =========================================================================
    // Mutation: endGame
    // =========================================================================

    @Test
    void endGame_returnsResponse() {
        var principal = createPrincipal("user-11");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(70L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.COMPLETE);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setEndDate(Instant.parse("2026-03-09T12:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(70L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.COMPLETE);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setEndDate(Instant.parse("2026-03-09T12:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setResultsFinalized(false);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(gameLifecycleService.endGame(eq(70L), any(Instant.class), eq(principal)))
                .thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);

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

    // =========================================================================
    // Mutation: finalizeGameResults
    // =========================================================================

    @Test
    void finalizeGameResults_returnsResponse() {
        var principal = createPrincipal("user-12");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(80L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.COMPLETE);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(true);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(80L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.COMPLETE);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setResultsFinalized(true);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(gameLifecycleService.finalizeGameResults(eq(80L), eq(principal))).thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);

        graphQlTester
                .document("""
                        mutation {
                          finalizeGameResults(input: { id: 80 }) {
                            ... on FinalizeGameResultsResponse {
                              game {
                                id
                                resultsFinalized
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("finalizeGameResults.game.id")
                .entity(String.class)
                .isEqualTo("80")
                .path("finalizeGameResults.game.resultsFinalized")
                .entity(Boolean.class)
                .isEqualTo(true);
    }

    // =========================================================================
    // Mutation: unfinalizeGameResults
    // =========================================================================

    @Test
    void unfinalizeGameResults_returnsResponse() {
        var principal = createPrincipal("user-13");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(90L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.COMPLETE);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(90L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.COMPLETE);
        dto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        dto.setVisibility(GameVisibility.PUBLIC);
        dto.setResultsFinalized(false);
        dto.setStatEntryMode(StatEntryMode.OPEN);

        when(gameLifecycleService.unfinalizeGameResults(eq(90L), eq(principal))).thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(dto);
        BasketballGameMetadata mockMetadata = new BasketballGameMetadata();
        mockMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(mockMetadata);

        graphQlTester
                .document("""
                        mutation {
                          unfinalizeGameResults(input: { id: 90 }) {
                            ... on UnfinalizeGameResultsResponse {
                              game {
                                id
                                resultsFinalized
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("unfinalizeGameResults.game.id")
                .entity(String.class)
                .isEqualTo("90")
                .path("unfinalizeGameResults.game.resultsFinalized")
                .entity(Boolean.class)
                .isEqualTo(false);
    }
}
