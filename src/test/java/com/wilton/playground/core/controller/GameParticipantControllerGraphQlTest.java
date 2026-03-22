package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.ParticipationType;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({GameParticipantController.class, GameController.class})
class GameParticipantControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private GameParticipantService gameParticipantService;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameLifecycleService gameLifecycleService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private FollowingActivityFeedService followingActivityFeedService;

    @MockitoBean
    private PlayerService playerService;

    @MockitoBean
    private ParticipantMetadataService participantMetadataService;

    @MockitoBean
    private ConversionService conversionService;

    // =========================================================================
    // SchemaMapping: Game.participants (team sport)
    // =========================================================================

    @Test
    void participants_returnsTeamInstances() {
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
        gameDto.setParticipationType(ParticipationType.TEAM);

        BasketballGameMetadata basketballMetadata = new BasketballGameMetadata();
        basketballMetadata.setFormat(BasketballFormat.FIVE_ON_FIVE);

        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(10L);
        teamInstance.setName("Team A");

        TeamInstanceGraphQLDto teamInstanceDto = new TeamInstanceGraphQLDto();
        teamInstanceDto.setId(10L);
        teamInstanceDto.setName("Team A");
        teamInstanceDto.setSportType(SportType.BASKETBALL);

        Window<TeamInstance> teamInstanceWindow = Window.from(List.of(teamInstance), ScrollPosition::offset, false);

        when(gameService.getGameStrict(eq(1L), eq(principal))).thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(gameDto);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(basketballMetadata);
        when(gameParticipantService.getTeamInstancesByGameId(eq(1L), any(Scrollable.class), eq(principal)))
                .thenReturn(teamInstanceWindow);
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            participants(first: 10) {
                              edges {
                                node {
                                  ... on TeamInstance {
                                    id
                                    name
                                  }
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.participants.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("game.participants.edges[0].node.name")
                .entity(String.class)
                .isEqualTo("Team A");
    }

    // =========================================================================
    // SchemaMapping: Game.participants (individual sport)
    // =========================================================================

    @Test
    void participants_returnsIndividualParticipants() {
        var principal = createPrincipal("user-2");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(2L);
        game.setSportType(SportType.TENNIS);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setResultsFinalized(false);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(2L);
        gameDto.setSportType(SportType.TENNIS);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        gameDto.setVisibility(GameVisibility.PUBLIC);
        gameDto.setResultsFinalized(false);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);
        gameDto.setParticipationType(ParticipationType.INDIVIDUAL);

        TennisGameMetadata tennisMetadata = new TennisGameMetadata();
        tennisMetadata.setFormat(TennisFormat.SINGLES);

        IndividualParticipant individual = new IndividualParticipant();
        individual.setId(20L);

        IndividualParticipantGraphQLDto individualDto = new IndividualParticipantGraphQLDto();
        individualDto.setId(20L);
        individualDto.setPlayerId(100L);
        individualDto.setSportType(SportType.TENNIS);

        Window<IndividualParticipant> individualWindow =
                Window.from(List.of(individual), ScrollPosition::offset, false);

        when(gameService.getGameStrict(eq(2L), eq(principal))).thenReturn(game);
        when(conversionService.convert(game, GameGraphQLDto.class)).thenReturn(gameDto);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(tennisMetadata);
        when(gameParticipantService.getIndividualParticipantsByGameId(eq(2L), any(Scrollable.class), eq(principal)))
                .thenReturn(individualWindow);
        when(conversionService.convert(individual, IndividualParticipantGraphQLDto.class))
                .thenReturn(individualDto);

        graphQlTester
                .document("""
                        query {
                          game(id: 2) {
                            participants(first: 10) {
                              edges {
                                node {
                                  ... on IndividualParticipant {
                                    id
                                  }
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.participants.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("20");
    }

    // =========================================================================
    // Mutation: addGameParticipant (team instance)
    // =========================================================================

    @Test
    void addGameParticipant_team_returnsResponse() {
        var principal = createPrincipal("user-3");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);

        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(10L);
        teamInstance.setName("Team A");
        teamInstance.setGame(game);

        TeamInstanceGraphQLDto teamInstanceDto = new TeamInstanceGraphQLDto();
        teamInstanceDto.setId(10L);
        teamInstanceDto.setName("Team A");
        teamInstanceDto.setSportType(SportType.BASKETBALL);

        Window<Game> gameWindow = Window.from(List.of(game), ScrollPosition::offset, false);

        when(conversionService.convert(any(), eq(CreateTeamInstanceRequest.class)))
                .thenReturn(new CreateTeamInstanceRequest());
        when(gameParticipantService.createTeamInstance(any(CreateTeamInstanceRequest.class), eq(principal)))
                .thenReturn(teamInstance);
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gameWindow);

        graphQlTester
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: 1, name: "Team A" } }) {
                            ... on AddGameParticipantResponse {
                              participant {
                                ... on TeamInstance {
                                  id
                                  name
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("addGameParticipant.participant.name")
                .entity(String.class)
                .isEqualTo("Team A");
    }

    // =========================================================================
    // Mutation: addGameParticipant (individual)
    // =========================================================================

    @Test
    void addGameParticipant_individual_returnsResponse() {
        var principal = createPrincipal("user-4");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(2L);
        game.setSportType(SportType.TENNIS);

        IndividualParticipant individual = new IndividualParticipant();
        individual.setId(20L);
        individual.setGame(game);

        IndividualParticipantGraphQLDto individualDto = new IndividualParticipantGraphQLDto();
        individualDto.setId(20L);
        individualDto.setPlayerId(100L);
        individualDto.setSportType(SportType.TENNIS);

        Window<Game> gameWindow = Window.from(List.of(game), ScrollPosition::offset, false);

        when(conversionService.convert(any(), eq(CreateIndividualParticipantRequest.class)))
                .thenReturn(new CreateIndividualParticipantRequest());
        when(gameParticipantService.createIndividualParticipant(
                        any(CreateIndividualParticipantRequest.class), eq(principal)))
                .thenReturn(individual);
        when(conversionService.convert(individual, IndividualParticipantGraphQLDto.class))
                .thenReturn(individualDto);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gameWindow);

        graphQlTester
                .document("""
                        mutation {
                          addGameParticipant(input: { individual: { gameId: 2, playerId: 100 } }) {
                            ... on AddGameParticipantResponse {
                              participant {
                                ... on IndividualParticipant {
                                  id
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .isEqualTo("20");
    }

    // =========================================================================
    // Mutation: addGameParticipant returns GameNotFoundError
    // =========================================================================

    @Test
    void addGameParticipant_returnsGameNotFoundError() {
        var principal = createPrincipal("user-5");
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(CreateTeamInstanceRequest.class)))
                .thenReturn(new CreateTeamInstanceRequest());
        when(gameParticipantService.createTeamInstance(any(CreateTeamInstanceRequest.class), eq(principal)))
                .thenThrow(new ResourceNotFoundException("game", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: 99, name: "Team X" } }) {
                            ... on GameNotFoundError {
                              message
                              gameId
                            }
                          }
                        }
                        """)
                .execute()
                .path("addGameParticipant.message")
                .entity(String.class)
                .matches(msg -> msg.contains("game"))
                .path("addGameParticipant.gameId")
                .entity(String.class)
                .isEqualTo("99");
    }

    // =========================================================================
    // Mutation: addGameParticipants (bulk)
    // =========================================================================

    @Test
    void addGameParticipants_returnsResponse() {
        var principal = createPrincipal("user-6");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);

        TeamInstance teamInstance1 = new TeamInstance();
        teamInstance1.setId(10L);
        teamInstance1.setName("Team A");
        teamInstance1.setGame(game);

        TeamInstance teamInstance2 = new TeamInstance();
        teamInstance2.setId(11L);
        teamInstance2.setName("Team B");
        teamInstance2.setGame(game);

        TeamInstanceGraphQLDto dto1 = new TeamInstanceGraphQLDto();
        dto1.setId(10L);
        dto1.setName("Team A");
        dto1.setSportType(SportType.BASKETBALL);

        TeamInstanceGraphQLDto dto2 = new TeamInstanceGraphQLDto();
        dto2.setId(11L);
        dto2.setName("Team B");
        dto2.setSportType(SportType.BASKETBALL);

        Window<Game> gameWindow = Window.from(List.of(game), ScrollPosition::offset, false);

        when(conversionService.convert(any(), eq(CreateTeamInstanceRequest.class)))
                .thenReturn(new CreateTeamInstanceRequest());
        when(gameParticipantService.createTeamInstances(any(), eq(principal)))
                .thenReturn(List.of(teamInstance1, teamInstance2));
        when(conversionService.convert(teamInstance1, TeamInstanceGraphQLDto.class))
                .thenReturn(dto1);
        when(conversionService.convert(teamInstance2, TeamInstanceGraphQLDto.class))
                .thenReturn(dto2);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gameWindow);

        graphQlTester
                .document("""
                        mutation {
                          addGameParticipants(input: {
                            teamInstances: {
                              gameId: 1,
                              teamInstances: [
                                { name: "Team A" },
                                { name: "Team B" }
                              ]
                            }
                          }) {
                            ... on AddGameParticipantsResponse {
                              participants {
                                ... on TeamInstance {
                                  id
                                  name
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("addGameParticipants.participants[0].id")
                .entity(String.class)
                .isEqualTo("10")
                .path("addGameParticipants.participants[0].name")
                .entity(String.class)
                .isEqualTo("Team A")
                .path("addGameParticipants.participants[1].id")
                .entity(String.class)
                .isEqualTo("11");
    }

    // =========================================================================
    // Mutation: updateGameParticipant
    // =========================================================================

    @Test
    void updateGameParticipant_returnsResponse() {
        var principal = createPrincipal("user-7");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);

        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(10L);
        teamInstance.setName("Updated Team");
        teamInstance.setGame(game);

        TeamInstanceGraphQLDto teamInstanceDto = new TeamInstanceGraphQLDto();
        teamInstanceDto.setId(10L);
        teamInstanceDto.setName("Updated Team");
        teamInstanceDto.setSportType(SportType.BASKETBALL);

        Window<Game> gameWindow = Window.from(List.of(game), ScrollPosition::offset, false);

        when(conversionService.convert(any(), eq(UpdateTeamInstanceRequest.class)))
                .thenReturn(new UpdateTeamInstanceRequest());
        when(gameParticipantService.updateTeamInstance(any(UpdateTeamInstanceRequest.class), eq(principal)))
                .thenReturn(teamInstance);
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gameWindow);

        graphQlTester
                .document("""
                        mutation {
                          updateGameParticipant(input: { teamInstance: { id: 10, name: "Updated Team" } }) {
                            ... on UpdateGameParticipantResponse {
                              participant {
                                ... on TeamInstance {
                                  id
                                  name
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("updateGameParticipant.participant.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("updateGameParticipant.participant.name")
                .entity(String.class)
                .isEqualTo("Updated Team");
    }

    // =========================================================================
    // Mutation: removeGameParticipant (team instance)
    // =========================================================================

    @Test
    void removeGameParticipant_returnsResponse() {
        var principal = createPrincipal("user-8");
        setAuthentication(principal);

        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(10L);

        when(gameParticipantService.deleteTeamInstance(eq(10L), eq(principal))).thenReturn(Optional.of(teamInstance));

        graphQlTester
                .document("""
                        mutation {
                          removeGameParticipant(input: { teamInstance: { id: 10 } }) {
                            ... on RemoveGameParticipantResponse {
                              id
                            }
                          }
                        }
                        """)
                .execute()
                .path("removeGameParticipant.id")
                .entity(String.class)
                .isEqualTo("10");
    }

    // =========================================================================
    // Mutation: addPlayerToTeamInstance
    // =========================================================================

    @Test
    void addPlayerToTeamInstance_returnsResponse() {
        var principal = createPrincipal("user-9");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);

        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(10L);
        teamInstance.setName("Team A");
        teamInstance.setGame(game);

        TeamInstanceGraphQLDto teamInstanceDto = new TeamInstanceGraphQLDto();
        teamInstanceDto.setId(10L);
        teamInstanceDto.setName("Team A");
        teamInstanceDto.setSportType(SportType.BASKETBALL);

        Window<Game> gameWindow = Window.from(List.of(game), ScrollPosition::offset, false);

        when(gameParticipantService.addPlayerToTeamInstance(eq(10L), eq(1L), eq(principal)))
                .thenReturn(teamInstance);
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gameWindow);

        graphQlTester
                .document("""
                        mutation {
                          addPlayerToTeamInstance(input: { teamInstanceId: 10, playerId: 1 }) {
                            ... on AddPlayerToTeamInstanceResponse {
                              teamInstance {
                                id
                                name
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("addPlayerToTeamInstance.teamInstance.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("addPlayerToTeamInstance.teamInstance.name")
                .entity(String.class)
                .isEqualTo("Team A");
    }

    // =========================================================================
    // Mutation: addPlayerToTeamInstance returns TeamInstanceNotFoundError
    // =========================================================================

    @Test
    void addPlayerToTeamInstance_returnsTeamInstanceNotFoundError() {
        var principal = createPrincipal("user-10");
        setAuthentication(principal);

        when(gameParticipantService.addPlayerToTeamInstance(eq(99L), anyLong(), eq(principal)))
                .thenThrow(new ResourceNotFoundException("team-instance", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          addPlayerToTeamInstance(input: { teamInstanceId: 99, playerId: 1 }) {
                            ... on TeamInstanceNotFoundError {
                              message
                              teamInstanceId
                            }
                          }
                        }
                        """)
                .execute()
                .path("addPlayerToTeamInstance.message")
                .entity(String.class)
                .matches(msg -> msg.contains("team-instance"))
                .path("addPlayerToTeamInstance.teamInstanceId")
                .entity(String.class)
                .isEqualTo("99");
    }

    // =========================================================================
    // Mutation: removePlayerFromTeamInstance
    // =========================================================================

    @Test
    void removePlayerFromTeamInstance_returnsResponse() {
        var principal = createPrincipal("user-11");
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);

        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(10L);
        teamInstance.setName("Team A");
        teamInstance.setGame(game);

        TeamInstanceGraphQLDto teamInstanceDto = new TeamInstanceGraphQLDto();
        teamInstanceDto.setId(10L);
        teamInstanceDto.setName("Team A");
        teamInstanceDto.setSportType(SportType.BASKETBALL);

        Window<Game> gameWindow = Window.from(List.of(game), ScrollPosition::offset, false);

        when(gameParticipantService.removePlayerFromTeamInstance(eq(10L), eq(1L), eq(principal)))
                .thenReturn(teamInstance);
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gameWindow);

        graphQlTester
                .document("""
                        mutation {
                          removePlayerFromTeamInstance(input: { teamInstanceId: 10, playerId: 1 }) {
                            ... on RemovePlayerFromTeamInstanceResponse {
                              teamInstance {
                                id
                                name
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("removePlayerFromTeamInstance.teamInstance.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("removePlayerFromTeamInstance.teamInstance.name")
                .entity(String.class)
                .isEqualTo("Team A");
    }
}
