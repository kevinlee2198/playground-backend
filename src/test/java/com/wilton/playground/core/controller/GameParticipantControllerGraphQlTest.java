package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.converter.IndividualParticipantToIndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.AddTeamInstanceDataGraphQLDto;
import com.wilton.playground.core.controller.dto.AddTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameRecordingGraphQLDto;
import com.wilton.playground.core.controller.dto.GuestParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GuestParticipant;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.exception.HiddenUserNotFoundException;
import com.wilton.playground.core.exception.PlayerLeftGameException;
import com.wilton.playground.core.exception.PlayerNotAddableException;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameCapabilityService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.core.service.impl.UserRosterCommands;
import com.wilton.playground.user.controller.dto.HiddenUserGraphQLDto;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.BlockedUserContextImpl;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({GameParticipantController.class, GameController.class})
class GameParticipantControllerGraphQlTest extends AbstractGraphQlTest {

    private static final String ROSTER_QUERY = """
            query {
              game(id: %d) {
                participants(first: 10) {
                  edges { node { ... on TeamInstance {
                    roster { __typename ... on User { id firstName } ... on HiddenUser { id } }
                  } } }
                }
              }
            }
            """;
    private static final String SINGLES_QUERY = """
            query {
              game(id: %d) {
                participants(first: 10) {
                  edges { node { ... on IndividualParticipant {
                    participant { __typename ... on User { id firstName } ... on HiddenUser { id } }
                  } } }
                }
              }
            }
            """;
    private static final String GUESTS_ADDED_BY_QUERY = """
            query {
              game(id: 1) {
                participants(first: 10) {
                  edges { node { ... on TeamInstance { guests { id addedBy { id } } } } }
                }
              }
            }
            """;

    @MockitoBean
    private GameParticipantService gameParticipantService;

    @MockitoBean
    private UserRosterCommands userRosterCommands;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameLifecycleService gameLifecycleService;

    @MockitoBean
    private GameCapabilityService gameCapabilityService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @MockitoBean
    private GameRepository gameRepository;

    @MockitoBean
    private FollowingActivityFeedService followingActivityFeedService;

    @MockitoBean
    private ParticipantMetadataService participantMetadataService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @Autowired
    private HiddenUsers hiddenUsers;

    @Test
    void participants_returnsTeamInstances() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(1L);
        gameDto.setSportType(SportType.BASKETBALL);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        gameDto.setVisibility(GameVisibility.PUBLIC);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);
        gameDto.setParticipationType(ParticipationType.TEAM);

        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(10L);
        teamInstance.setName("Team A");

        TeamInstanceGraphQLDto teamInstanceDto = new TeamInstanceGraphQLDto();
        teamInstanceDto.setId(10L);
        teamInstanceDto.setName("Team A");
        teamInstanceDto.setSportType(SportType.BASKETBALL);

        Window<TeamInstance> teamInstanceWindow = Window.from(List.of(teamInstance), ScrollPosition::offset, false);

        when(gameService.getGameStrict(eq(1L), eq(principal), isNull())).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(gameDto);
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

    @Test
    void participants_returnsIndividualParticipants() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(2L);
        game.setSportType(SportType.TENNIS);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(2L);
        gameDto.setSportType(SportType.TENNIS);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        gameDto.setVisibility(GameVisibility.PUBLIC);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);
        gameDto.setParticipationType(ParticipationType.INDIVIDUAL);

        IndividualParticipant individual = new IndividualParticipant();
        individual.setId(20L);

        IndividualParticipantGraphQLDto individualDto = new IndividualParticipantGraphQLDto();
        individualDto.setId(20L);
        individualDto.setUserId(100L);
        individualDto.setSportType(SportType.TENNIS);

        Window<IndividualParticipant> individualWindow =
                Window.from(List.of(individual), ScrollPosition::offset, false);

        when(gameService.getGameStrict(eq(2L), eq(principal), isNull())).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(gameDto);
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

    @Test
    void addGameParticipant_team_returnsResponse() {
        var principal = TestConstants.principal(3L);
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
        when(userRosterCommands.createTeamInstance(any(CreateTeamInstanceRequest.class), eq(principal)))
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

    @Test
    void addGameParticipant_individual_returnsResponse() {
        var principal = TestConstants.principal(4L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(2L);
        game.setSportType(SportType.TENNIS);

        IndividualParticipant individual = new IndividualParticipant();
        individual.setId(20L);
        individual.setGame(game);

        IndividualParticipantGraphQLDto individualDto = new IndividualParticipantGraphQLDto();
        individualDto.setId(20L);
        individualDto.setUserId(100L);
        individualDto.setSportType(SportType.TENNIS);

        Window<Game> gameWindow = Window.from(List.of(game), ScrollPosition::offset, false);

        when(conversionService.convert(any(), eq(CreateIndividualParticipantRequest.class)))
                .thenReturn(new CreateIndividualParticipantRequest());
        when(userRosterCommands.addIndividualParticipant(any(CreateIndividualParticipantRequest.class), eq(principal)))
                .thenReturn(individual);
        when(conversionService.convert(individual, IndividualParticipantGraphQLDto.class))
                .thenReturn(individualDto);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gameWindow);

        graphQlTester
                .document("""
                        mutation {
                          addGameParticipant(input: { individual: { gameId: 2, userId: 100 } }) {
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

    @Test
    void addGameParticipant_returnsGameNotFoundError() {
        var principal = TestConstants.principal(5L);
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(CreateTeamInstanceRequest.class)))
                .thenReturn(new CreateTeamInstanceRequest());
        when(userRosterCommands.createTeamInstance(any(CreateTeamInstanceRequest.class), eq(principal)))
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

    @Test
    void addGameParticipants_returnsResponse() {
        var principal = TestConstants.principal(6L);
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
        when(userRosterCommands.createTeamInstances(any(), eq(principal)))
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

    @Test
    void updateGameParticipant_returnsResponse() {
        var principal = TestConstants.principal(7L);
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
        when(userRosterCommands.updateTeamInstance(any(UpdateTeamInstanceRequest.class), eq(principal)))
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

    @Test
    void updateGameParticipants_21TeamInstances_isTopLevelBadRequest() {
        setAuthentication(TestConstants.principal(7L));

        graphQlTester
                .document(updateTeamInstancesMutation(21))
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "BAD_REQUEST".equals(error.getErrorType().toString()))
                .verify()
                .path("updateGameParticipants")
                .pathDoesNotExist();
        verifyNoInteractions(gameParticipantService, userRosterCommands);
    }

    @Test
    void updateGameParticipants_20TeamInstances_isAccepted() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.updateTeamInstances(anyList(), eq(principal))).thenReturn(List.of());
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));

        graphQlTester
                .document(updateTeamInstancesMutation(20))
                .execute()
                .path("updateGameParticipants.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameParticipantsResponse");
        verify(userRosterCommands).updateTeamInstances(argThat(requests -> requests.size() == 20), eq(principal));
    }

    @Test
    void addUsersToTeamInstance_101Users_isTopLevelBadRequest() {
        setAuthentication(TestConstants.principal(7L));

        assertTopLevelBadRequest(
                "addUsersToTeamInstance(input: { teamInstanceId: 10, userIds: [ %s ] })".formatted(userIds(101)),
                "addUsersToTeamInstance");
        verifyNoInteractions(gameParticipantService, userRosterCommands);
    }

    @Test
    void addUsersToTeamInstance_100Users_isNotRefusedByValidation() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.addUsersToTeamInstance(eq(10L), any(), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "addUsersToTeamInstance(input: { teamInstanceId: 10, userIds: [ %s ] })".formatted(userIds(100)),
                "addUsersToTeamInstance");
        verify(userRosterCommands).addUsersToTeamInstance(eq(10L), argThat(ids -> ids.size() == 100), eq(principal));
    }

    @Test
    void addGameParticipants_101Individuals_isTopLevelBadRequest() {
        setAuthentication(TestConstants.principal(7L));

        assertTopLevelBadRequest(
                "addGameParticipants(input: { individuals: { gameId: 7, userIds: [ %s ] } })".formatted(userIds(101)),
                "addGameParticipants");
        verifyNoInteractions(gameParticipantService, userRosterCommands);
    }

    @Test
    void addGameParticipants_100Individuals_isNotRefusedByValidation() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        stubSportTypeLookup(principal);
        when(userRosterCommands.addIndividualParticipants(eq(7L), any(), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "addGameParticipants(input: { individuals: { gameId: 7, userIds: [ %s ] } })".formatted(userIds(100)),
                "addGameParticipants");
        verify(userRosterCommands).addIndividualParticipants(eq(7L), argThat(ids -> ids.size() == 100), eq(principal));
    }

    @Test
    void addGameParticipant_teamWith101Users_isTopLevelBadRequest() {
        setAuthentication(TestConstants.principal(7L));

        assertTopLevelBadRequest(
                "addGameParticipant(input: { teamInstance: { gameId: 7, name: \"Team\", userIds: [ %s ] } })"
                        .formatted(userIds(101)),
                "addGameParticipant");
        verifyNoInteractions(gameParticipantService, userRosterCommands);
    }

    @Test
    void addGameParticipant_teamWith100Users_isNotRefusedByValidation() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(conversionService.convert(any(), eq(CreateTeamInstanceRequest.class)))
                .thenReturn(new CreateTeamInstanceRequest());
        when(userRosterCommands.createTeamInstance(any(CreateTeamInstanceRequest.class), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "addGameParticipant(input: { teamInstance: { gameId: 7, name: \"Team\", userIds: [ %s ] } })"
                        .formatted(userIds(100)),
                "addGameParticipant");
        verify(conversionService)
                .convert(
                        argThat((Object dto) -> dto instanceof AddTeamInstanceInputGraphQLDto team
                                && team.userIds().size() == 100),
                        eq(CreateTeamInstanceRequest.class));
    }

    @Test
    void addGameParticipants_aTeamWith101Users_isTopLevelBadRequest() {
        setAuthentication(TestConstants.principal(7L));

        assertTopLevelBadRequest(
                ("addGameParticipants(input: { teamInstances: { gameId: 7, teamInstances: ["
                                + " { name: \"A\" }, { name: \"B\", userIds: [ %s ] } ] } })")
                        .formatted(userIds(101)),
                "addGameParticipants");
        verifyNoInteractions(gameParticipantService, userRosterCommands);
    }

    @Test
    void addGameParticipants_aTeamWith100Users_isNotRefusedByValidation() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        stubSportTypeLookup(principal);
        when(conversionService.convert(any(), eq(CreateTeamInstanceRequest.class)))
                .thenReturn(new CreateTeamInstanceRequest());
        when(userRosterCommands.createTeamInstances(anyList(), eq(principal))).thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                ("addGameParticipants(input: { teamInstances: { gameId: 7, teamInstances: ["
                                + " { name: \"A\" }, { name: \"B\", userIds: [ %s ] } ] } })")
                        .formatted(userIds(100)),
                "addGameParticipants");
        verify(conversionService)
                .convert(
                        argThat((Object dto) -> dto instanceof AddTeamInstanceDataGraphQLDto data
                                && data.userIds() != null
                                && data.userIds().size() == 100),
                        eq(CreateTeamInstanceRequest.class));
    }

    @Test
    void addGameParticipants_21Teams_isTopLevelBadRequest() {
        setAuthentication(TestConstants.principal(7L));

        assertTopLevelBadRequest(addTeamsCall(21), "addGameParticipants");
        verifyNoInteractions(gameParticipantService, userRosterCommands);
    }

    @Test
    void addGameParticipants_20Teams_isNotRefusedByValidation() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        stubSportTypeLookup(principal);
        when(conversionService.convert(any(), eq(CreateTeamInstanceRequest.class)))
                .thenReturn(new CreateTeamInstanceRequest());
        when(userRosterCommands.createTeamInstances(anyList(), eq(principal))).thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(addTeamsCall(20), "addGameParticipants");
        verify(userRosterCommands).createTeamInstances(argThat(requests -> requests.size() == 20), eq(principal));
    }

    private static String addTeamsCall(int count) {
        String teams = IntStream.rangeClosed(1, count)
                .mapToObj("{ name: \"T%d\" }"::formatted)
                .collect(Collectors.joining(", "));
        return "addGameParticipants(input: { teamInstances: { gameId: 7, teamInstances: [ %s ] } })".formatted(teams);
    }

    @Test
    void updateGameParticipant_rosterOf101Users_isTopLevelBadRequest() {
        setAuthentication(TestConstants.principal(7L));

        assertTopLevelBadRequest(
                "updateGameParticipant(input: { teamInstance: { id: 10, userIds: [ %s ] } })".formatted(userIds(101)),
                "updateGameParticipant");
        verifyNoInteractions(gameParticipantService, userRosterCommands);
    }

    @Test
    void updateGameParticipant_rosterOf100Users_isNotRefusedByValidation() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(conversionService.convert(any(), eq(UpdateTeamInstanceRequest.class)))
                .thenReturn(new UpdateTeamInstanceRequest());
        when(userRosterCommands.updateTeamInstance(any(UpdateTeamInstanceRequest.class), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "updateGameParticipant(input: { teamInstance: { id: 10, userIds: [ %s ] } })".formatted(userIds(100)),
                "updateGameParticipant");
        verify(conversionService)
                .convert(
                        argThat((Object dto) -> dto instanceof UpdateTeamInstanceInputGraphQLDto update
                                && update.userIds().value().size() == 100),
                        eq(UpdateTeamInstanceRequest.class));
    }

    @Test
    void updateGameParticipants_aRosterOf101Users_isTopLevelBadRequest() {
        setAuthentication(TestConstants.principal(7L));

        assertTopLevelBadRequest(
                "updateGameParticipants(input: { teamInstances: { teamInstances: [ { id: 10 }, { id: 11, userIds: [ %s ] } ] } })"
                        .formatted(userIds(101)),
                "updateGameParticipants");
        verifyNoInteractions(gameParticipantService, userRosterCommands);
    }

    @Test
    void updateGameParticipants_aRosterOf100Users_isNotRefusedByValidation() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.updateTeamInstances(anyList(), eq(principal))).thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "updateGameParticipants(input: { teamInstances: { teamInstances: [ { id: 10 }, { id: 11, userIds: [ %s ] } ] } })"
                        .formatted(userIds(100)),
                "updateGameParticipants");
        verify(conversionService)
                .convert(
                        argThat((Object dto) -> dto instanceof UpdateTeamInstanceInputGraphQLDto update
                                && update.userIds().isPresent()
                                && update.userIds().value().size() == 100),
                        eq(UpdateTeamInstanceRequest.class));
    }

    private void stubSportTypeLookup(PlaygroundPrincipal principal) {
        Game game = new Game();
        game.setId(7L);
        game.setSportType(SportType.BASKETBALL);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(Window.from(List.of(game), ScrollPosition::offset, false));
    }

    @Test
    void removeUsersFromTeamInstance_101Users_isTopLevelBadRequest() {
        setAuthentication(TestConstants.principal(7L));

        assertTopLevelBadRequest(
                "removeUsersFromTeamInstance(input: { teamInstanceId: 10, userIds: [ %s ] })".formatted(userIds(101)),
                "removeUsersFromTeamInstance");
        verifyNoInteractions(gameParticipantService);
    }

    @Test
    void removeUsersFromTeamInstance_100Users_isNotRefusedByValidation() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(gameParticipantService.removeUsersFromTeamInstance(eq(10L), any(), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "removeUsersFromTeamInstance(input: { teamInstanceId: 10, userIds: [ %s ] })".formatted(userIds(100)),
                "removeUsersFromTeamInstance");
        verify(gameParticipantService)
                .removeUsersFromTeamInstance(eq(10L), argThat(ids -> ids.size() == 100), eq(principal));
    }

    private void assertTopLevelBadRequest(String call, String field) {
        graphQlTester
                .document("mutation { " + call + " { __typename } }")
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "BAD_REQUEST".equals(error.getErrorType().toString()))
                .verify()
                .path(field)
                .pathDoesNotExist();
    }

    private static String userIds(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(Integer::toString).collect(Collectors.joining(", "));
    }

    @Test
    void updateGameParticipant_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(conversionService.convert(any(), eq(UpdateTeamInstanceRequest.class)))
                .thenReturn(new UpdateTeamInstanceRequest());
        when(userRosterCommands.updateTeamInstance(any(UpdateTeamInstanceRequest.class), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "updateGameParticipant(input: { teamInstance: { id: 10, name: \"Renamed\" } })",
                "updateGameParticipant");
    }

    @Test
    void updateGameParticipants_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.updateTeamInstances(anyList(), eq(principal))).thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "updateGameParticipants(input: { teamInstances: { teamInstances: [ { id: 10 }, { id: 11 } ] } })",
                "updateGameParticipants");
    }

    @Test
    void addGameParticipant_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(conversionService.convert(any(), eq(CreateTeamInstanceRequest.class)))
                .thenReturn(new CreateTeamInstanceRequest());
        when(userRosterCommands.createTeamInstance(any(CreateTeamInstanceRequest.class), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "addGameParticipant(input: { teamInstance: { gameId: 7, name: \"Team A\" } })", "addGameParticipant");
    }

    @Test
    void addGameParticipants_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        Game game = new Game();
        game.setId(7L);
        game.setSportType(SportType.BASKETBALL);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(Window.from(List.of(game), ScrollPosition::offset, false));
        when(conversionService.convert(any(), eq(CreateTeamInstanceRequest.class)))
                .thenReturn(new CreateTeamInstanceRequest());
        when(userRosterCommands.createTeamInstances(anyList(), eq(principal))).thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "addGameParticipants(input: { teamInstances: { gameId: 7, teamInstances: [ { name: \"Team A\" } ] } })",
                "addGameParticipants");
    }

    @Test
    void removeGameParticipant_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(gameParticipantService.deleteTeamInstance(eq(10L), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError("removeGameParticipant(input: { teamInstance: { id: 10 } })", "removeGameParticipant");
    }

    @Test
    void removeGameParticipants_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(gameParticipantService.deleteIndividualParticipants(eq(Set.of(100L, 101L)), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "removeGameParticipants(input: { individuals: { ids: [100, 101] } })", "removeGameParticipants");
    }

    @Test
    void addUserToTeamInstance_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.addUserToTeamInstance(eq(10L), eq(7L), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "addUserToTeamInstance(input: { teamInstanceId: 10, userId: 7 })", "addUserToTeamInstance");
    }

    @Test
    void addUsersToTeamInstance_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.addUsersToTeamInstance(eq(10L), eq(Set.of(1L, 2L)), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "addUsersToTeamInstance(input: { teamInstanceId: 10, userIds: [1, 2] })", "addUsersToTeamInstance");
    }

    @Test
    void addGuestToTeamInstance_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(gameParticipantService.addGuestToTeamInstance(eq(10L), eq("Dave"), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "addGuestToTeamInstance(input: { teamInstanceId: 10, displayName: \"Dave\" })",
                "addGuestToTeamInstance");
    }

    @Test
    void addGuestToTeamInstance_101Characters_isBadRequest_serviceNotCalled() {
        setAuthentication(TestConstants.principal(7L));

        assertTopLevelBadRequest(
                "addGuestToTeamInstance(input: { teamInstanceId: 10, displayName: \"%s\" })".formatted("a".repeat(101)),
                "addGuestToTeamInstance");
        verifyNoInteractions(gameParticipantService);
    }

    @Test
    void addGuestToTeamInstance_100Characters_reachesTheService() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        String name = "a".repeat(100);
        when(gameParticipantService.addGuestToTeamInstance(eq(10L), eq(name), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "addGuestToTeamInstance(input: { teamInstanceId: 10, displayName: \"%s\" })".formatted(name),
                "addGuestToTeamInstance");
        verify(gameParticipantService).addGuestToTeamInstance(10L, name, principal);
    }

    @Test
    void removeUserFromTeamInstance_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(gameParticipantService.removeUserFromTeamInstance(eq(10L), eq(7L), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "removeUserFromTeamInstance(input: { teamInstanceId: 10, userId: 7 })", "removeUserFromTeamInstance");
    }

    @Test
    void removeUsersFromTeamInstance_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(gameParticipantService.removeUsersFromTeamInstance(eq(10L), eq(Set.of(1L, 2L)), eq(principal)))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(
                "removeUsersFromTeamInstance(input: { teamInstanceId: 10, userIds: [1, 2] })",
                "removeUsersFromTeamInstance");
    }

    private static final String HIDDEN_USER_ID = "hiddenUserHandle-0123x";
    private static final String REMOVE_HIDDEN_USER_CALL =
            "removeHiddenUserFromTeamInstance(input: { teamInstanceId: 10, hiddenUserId: \"%s\" })"
                    .formatted(HIDDEN_USER_ID);

    @Test
    void removeHiddenUser_success_returnsTheTeam() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);
        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(10L);
        teamInstance.setGame(game);
        TeamInstanceGraphQLDto teamInstanceDto = new TeamInstanceGraphQLDto();
        teamInstanceDto.setId(10L);
        teamInstanceDto.setGameId(1L);
        when(gameParticipantService.removeHiddenUserFromTeamInstance(10L, HIDDEN_USER_ID, principal))
                .thenReturn(teamInstance);
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(Window.from(List.of(game), ScrollPosition::offset, false));

        graphQlTester
                .document("mutation { " + REMOVE_HIDDEN_USER_CALL
                        + " { __typename ... on RemoveHiddenUserFromTeamInstanceResponse { teamInstance { id } } } }")
                .execute()
                .path("removeHiddenUserFromTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("RemoveHiddenUserFromTeamInstanceResponse")
                .path("removeHiddenUserFromTeamInstance.teamInstance.id")
                .entity(String.class)
                .isEqualTo("10");
        assertThat(teamInstanceDto.getSportType()).isEqualTo(SportType.BASKETBALL);
    }

    @Test
    void removeHiddenUser_teamMissing_teamInstanceNotFoundError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(gameParticipantService.removeHiddenUserFromTeamInstance(10L, HIDDEN_USER_ID, principal))
                .thenThrow(new ResourceNotFoundException("team-instance", "id", 10L));

        graphQlTester
                .document("mutation { " + REMOVE_HIDDEN_USER_CALL
                        + " { __typename ... on TeamInstanceNotFoundError { teamInstanceId } } }")
                .execute()
                .path("removeHiddenUserFromTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("TeamInstanceNotFoundError")
                .path("removeHiddenUserFromTeamInstance.teamInstanceId")
                .entity(String.class)
                .isEqualTo("10");
    }

    @Test
    void removeHiddenUser_noMatch_hiddenUserNotFoundError_onlyMessage() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(gameParticipantService.removeHiddenUserFromTeamInstance(10L, HIDDEN_USER_ID, principal))
                .thenThrow(new HiddenUserNotFoundException());

        graphQlTester
                .document("mutation { " + REMOVE_HIDDEN_USER_CALL + " { __typename ... on Error { message } } }")
                .execute()
                .path("removeHiddenUserFromTeamInstance")
                .entity(Map.class)
                .isEqualTo(Map.of(
                        "__typename",
                        "HiddenUserNotFoundError",
                        "message",
                        "No one on this team matches that hidden player."));
        graphQlTester
                .document("query { __type(name: \"HiddenUserNotFoundError\") { fields { name } } }")
                .execute()
                .path("__type.fields[*].name")
                .entityList(String.class)
                .containsExactly("message");
    }

    @Test
    void removeHiddenUser_archived_gameReadOnlyError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(gameParticipantService.removeHiddenUserFromTeamInstance(10L, HIDDEN_USER_ID, principal))
                .thenThrow(new GameReadOnlyException(7L));

        assertGameReadOnlyError(REMOVE_HIDDEN_USER_CALL, "removeHiddenUserFromTeamInstance");
    }

    @Test
    void removeHiddenUser_signedOut_refused() {
        graphQlTester
                .document("mutation { " + REMOVE_HIDDEN_USER_CALL + " { __typename } }")
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "UNAUTHORIZED".equals(error.getErrorType().toString()))
                .verify()
                .path("removeHiddenUserFromTeamInstance")
                .pathDoesNotExist();
        verifyNoInteractions(gameParticipantService);
    }

    private static final PlayerNotAddableException NOT_ADDABLE = new PlayerNotAddableException(List.of(33L, 31L));

    @Test
    void addGameParticipant_playerNotAddable_returnsTheTypedError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(conversionService.convert(any(), eq(CreateIndividualParticipantRequest.class)))
                .thenReturn(new CreateIndividualParticipantRequest());
        when(userRosterCommands.addIndividualParticipant(any(CreateIndividualParticipantRequest.class), eq(principal)))
                .thenThrow(NOT_ADDABLE);

        assertPlayerNotAddableError(
                "addGameParticipant(input: { individual: { gameId: 7, userId: 31 } })", "addGameParticipant");
    }

    @Test
    void addGameParticipants_playerNotAddable_returnsTheTypedError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        stubSportTypeLookup(principal);
        when(userRosterCommands.addIndividualParticipants(eq(7L), any(), eq(principal)))
                .thenThrow(NOT_ADDABLE);

        assertPlayerNotAddableError(
                "addGameParticipants(input: { individuals: { gameId: 7, userIds: [31, 32, 33] } })",
                "addGameParticipants");
    }

    @Test
    void updateGameParticipant_playerNotAddable_returnsTheTypedError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(conversionService.convert(any(), eq(UpdateTeamInstanceRequest.class)))
                .thenReturn(new UpdateTeamInstanceRequest());
        when(userRosterCommands.updateTeamInstance(any(UpdateTeamInstanceRequest.class), eq(principal)))
                .thenThrow(NOT_ADDABLE);

        assertPlayerNotAddableError(
                "updateGameParticipant(input: { teamInstance: { id: 10, userIds: [31, 33] } })",
                "updateGameParticipant");
    }

    @Test
    void updateGameParticipants_playerNotAddable_returnsTheTypedError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.updateTeamInstances(anyList(), eq(principal))).thenThrow(NOT_ADDABLE);

        assertPlayerNotAddableError(
                "updateGameParticipants(input: { teamInstances: { teamInstances: [ { id: 10, userIds: [31] },"
                        + " { id: 11, userIds: [33] } ] } })",
                "updateGameParticipants");
    }

    @Test
    void addUserToTeamInstance_playerNotAddable_returnsTheTypedError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.addUserToTeamInstance(eq(10L), eq(31L), eq(principal)))
                .thenThrow(NOT_ADDABLE);

        assertPlayerNotAddableError(
                "addUserToTeamInstance(input: { teamInstanceId: 10, userId: 31 })", "addUserToTeamInstance");
    }

    @Test
    void addUsersToTeamInstance_playerNotAddable_returnsTheTypedError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.addUsersToTeamInstance(eq(10L), eq(Set.of(31L, 33L)), eq(principal)))
                .thenThrow(NOT_ADDABLE);

        assertPlayerNotAddableError(
                "addUsersToTeamInstance(input: { teamInstanceId: 10, userIds: [31, 33] })", "addUsersToTeamInstance");
    }

    @Test
    void addUsersToTeamInstance_unknownUser_returnsUserNotFoundErrorWithTheId() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.addUsersToTeamInstance(eq(10L), eq(Set.of(31L, 33L)), eq(principal)))
                .thenThrow(new ResourceNotFoundException("user", "id", 33L));

        graphQlTester
                .document("mutation { addUsersToTeamInstance(input: { teamInstanceId: 10, userIds: [31, 33] }) {"
                        + " __typename ... on UserNotFoundError { message userId } } }")
                .execute()
                .path("addUsersToTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("UserNotFoundError")
                .path("addUsersToTeamInstance.message")
                .entity(String.class)
                .isEqualTo("user not found with id : '33'")
                .path("addUsersToTeamInstance.userId")
                .entity(String.class)
                .isEqualTo("33");
    }

    private void assertPlayerNotAddableError(String call, String field) {
        graphQlTester
                .document("mutation { " + call + " { __typename ... on PlayerNotAddableError { message userIds } } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .isEqualTo("PlayerNotAddableError")
                .path(field + ".message")
                .entity(String.class)
                .isEqualTo("These accounts can't be added to this game.")
                .path(field + ".userIds")
                .entityList(String.class)
                .containsExactly("31", "33");
    }

    private static final List<String> ADD_CALLS = List.of(
            "addGameParticipant(input: { individual: { gameId: 7, userId: 31 } })",
            "addGameParticipant(input: { teamInstance: { gameId: 7, name: \"Team A\", userIds: [31, 33] } })",
            "addGameParticipants(input: { individuals: { gameId: 7, userIds: [31, 33] } })",
            "addGameParticipants(input: { teamInstances: { gameId: 7, teamInstances: [ { name: \"A\", userIds: [31] } ] } })");

    private static final List<String> UPDATE_AND_ADD_USER_CALLS = List.of(
            "updateGameParticipant(input: { teamInstance: { id: 10, userIds: [31, 33] } })",
            "updateGameParticipants(input: { teamInstances: { teamInstances: [ { id: 10, userIds: [31] },"
                    + " { id: 11, userIds: [33] } ] } })",
            "addUserToTeamInstance(input: { teamInstanceId: 10, userId: 31 })",
            "addUsersToTeamInstance(input: { teamInstanceId: 10, userIds: [31, 33] })");

    @Test
    void addUsersToTeamInstance_invalidInput_mapsToInvalidInputError() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        stubEveryRosterCommandThrows(principal, new InvalidInputException("userIds", "SIDE_SIZE"));

        for (String call : concat(ADD_CALLS, UPDATE_AND_ADD_USER_CALLS)) {
            String field = call.substring(0, call.indexOf('('));
            graphQlTester
                    .document(
                            "mutation { " + call + " { __typename ... on InvalidInputError { message field code } } }")
                    .execute()
                    .path(field + ".__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidInputError")
                    .path(field + ".field")
                    .entity(String.class)
                    .isEqualTo("userIds")
                    .path(field + ".code")
                    .entity(String.class)
                    .isEqualTo("SIDE_SIZE")
                    .path(field + ".message")
                    .entity(String.class)
                    .isEqualTo("This side has too many players.");
        }
    }

    @Test
    void addGameParticipant_playerLeftGame_mapsWithIdsAndFixedMessage() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        stubEveryRosterCommandThrows(principal, new PlayerLeftGameException(List.of(33L, 31L)));

        ADD_CALLS.forEach(this::assertPlayerLeftGameError);
    }

    @Test
    void updateGameParticipants_playerLeftGame_maps() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        stubEveryRosterCommandThrows(principal, new PlayerLeftGameException(List.of(33L, 31L)));

        UPDATE_AND_ADD_USER_CALLS.forEach(this::assertPlayerLeftGameError);
    }

    @Test
    void updateGameParticipants_sameTeamTwice_badRequest() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.updateTeamInstances(anyList(), eq(principal)))
                .thenThrow(new IllegalArgumentException("A batch may name each team instance once"));

        graphQlTester
                .document("mutation { updateGameParticipants(input: { teamInstances: { teamInstances: ["
                        + " { id: 10, name: \"A\" }, { id: 10, name: \"B\" } ] } }) { __typename } }")
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "BAD_REQUEST".equals(error.getErrorType().toString())
                        && "A batch may name each team instance once".equals(error.getMessage()))
                .verify()
                .path("updateGameParticipants")
                .pathDoesNotExist();
    }

    @Test
    void updateGameParticipant_nullNotAllowed_staysTopLevelBadRequest() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(conversionService.convert(any(), eq(UpdateTeamInstanceRequest.class)))
                .thenReturn(new UpdateTeamInstanceRequest());
        when(userRosterCommands.updateTeamInstance(any(UpdateTeamInstanceRequest.class), eq(principal)))
                .thenThrow(new InvalidInputException("name", "NULL_NOT_ALLOWED"));

        assertTopLevelNullNotAllowed(
                "updateGameParticipant(input: { teamInstance: { id: 10, name: null } })", "updateGameParticipant");
    }

    @Test
    void updateGameParticipants_nullNotAllowed_staysTopLevelBadRequest() {
        var principal = TestConstants.principal(7L);
        setAuthentication(principal);
        when(userRosterCommands.updateTeamInstances(anyList(), eq(principal)))
                .thenThrow(new InvalidInputException("name", "NULL_NOT_ALLOWED"));

        assertTopLevelNullNotAllowed(
                "updateGameParticipants(input: { teamInstances: { teamInstances: [ { id: 10, name: null } ] } })",
                "updateGameParticipants");
    }

    private void assertTopLevelNullNotAllowed(String call, String field) {
        graphQlTester
                .document("mutation { " + call + " { __typename ... on InvalidInputError { field code } } }")
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "BAD_REQUEST".equals(error.getErrorType().toString())
                        && "This field cannot be cleared.".equals(error.getMessage())
                        && "name".equals(error.getExtensions().get("field"))
                        && "NULL_NOT_ALLOWED".equals(error.getExtensions().get("code")))
                .verify()
                .path(field)
                .pathDoesNotExist();
    }

    private void stubEveryRosterCommandThrows(PlaygroundPrincipal principal, RuntimeException e) {
        stubSportTypeLookup(principal);
        when(conversionService.convert(any(), eq(CreateIndividualParticipantRequest.class)))
                .thenReturn(new CreateIndividualParticipantRequest());
        when(conversionService.convert(any(), eq(CreateTeamInstanceRequest.class)))
                .thenReturn(new CreateTeamInstanceRequest());
        when(conversionService.convert(any(), eq(UpdateTeamInstanceRequest.class)))
                .thenReturn(new UpdateTeamInstanceRequest());
        when(userRosterCommands.addIndividualParticipant(any(CreateIndividualParticipantRequest.class), eq(principal)))
                .thenThrow(e);
        when(userRosterCommands.addIndividualParticipants(eq(7L), any(), eq(principal)))
                .thenThrow(e);
        when(userRosterCommands.createTeamInstance(any(CreateTeamInstanceRequest.class), eq(principal)))
                .thenThrow(e);
        when(userRosterCommands.createTeamInstances(anyList(), eq(principal))).thenThrow(e);
        when(userRosterCommands.updateTeamInstance(any(UpdateTeamInstanceRequest.class), eq(principal)))
                .thenThrow(e);
        when(userRosterCommands.updateTeamInstances(anyList(), eq(principal))).thenThrow(e);
        when(userRosterCommands.addUserToTeamInstance(eq(10L), any(), eq(principal)))
                .thenThrow(e);
        when(userRosterCommands.addUsersToTeamInstance(eq(10L), any(), eq(principal)))
                .thenThrow(e);
    }

    private void assertPlayerLeftGameError(String call) {
        String field = call.substring(0, call.indexOf('('));
        graphQlTester
                .document("mutation { " + call + " { __typename ... on PlayerLeftGameError { message userIds } } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .isEqualTo("PlayerLeftGameError")
                .path(field + ".message")
                .entity(String.class)
                .isEqualTo("These accounts removed themselves from this game.")
                .path(field + ".userIds")
                .entityList(String.class)
                .containsExactly("31", "33");
    }

    private static List<String> concat(List<String> first, List<String> second) {
        return Stream.concat(first.stream(), second.stream()).toList();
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

    private static String updateTeamInstancesMutation(int count) {
        String teamInstances = IntStream.rangeClosed(1, count)
                .mapToObj("{ id: %d }"::formatted)
                .collect(Collectors.joining(", "));
        return """
                mutation {
                  updateGameParticipants(input: { teamInstances: { teamInstances: [ %s ] } }) { __typename }
                }
                """.formatted(teamInstances);
    }

    @Test
    void removeGameParticipant_returnsResponse() {
        var principal = TestConstants.principal(8L);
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

    @Test
    void addUserToTeamInstance_returnsResponse() {
        var principal = TestConstants.principal(9L);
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

        when(userRosterCommands.addUserToTeamInstance(eq(10L), eq(1L), eq(principal)))
                .thenReturn(teamInstance);
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gameWindow);

        graphQlTester
                .document("""
                        mutation {
                          addUserToTeamInstance(input: { teamInstanceId: 10, userId: 1 }) {
                            ... on AddUserToTeamInstanceResponse {
                              teamInstance {
                                id
                                name
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("addUserToTeamInstance.teamInstance.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("addUserToTeamInstance.teamInstance.name")
                .entity(String.class)
                .isEqualTo("Team A");
    }

    private GameGraphQLDto stubGame(Long id, SportType sport, ParticipationType participationType) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(sport);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        game.setVisibility(GameVisibility.PRIVATE);
        game.setStatEntryMode(StatEntryMode.OPEN);

        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(id);
        gameDto.setSportType(sport);
        gameDto.setGameStatus(GameStatus.SCHEDULED);
        gameDto.setStartDate(Instant.parse("2026-03-09T10:00:00Z"));
        gameDto.setVisibility(GameVisibility.PRIVATE);
        gameDto.setStatEntryMode(StatEntryMode.OPEN);
        gameDto.setParticipationType(participationType);

        when(gameService.getGameStrict(eq(id), any(), isNull())).thenReturn(game);
        when(gameGraphQLDtoFactory.create(game)).thenReturn(gameDto);
        return gameDto;
    }

    private GuestParticipant stubGuest(Long id, String displayName, Long addedBy) {
        GuestParticipant guest = new GuestParticipant();
        guest.setId(id);
        guest.setDisplayName(displayName);
        guest.setAddedByUserId(addedBy);
        when(conversionService.convert(guest, GuestParticipantGraphQLDto.class))
                .thenReturn(new GuestParticipantGraphQLDto(id, displayName, addedBy, null));
        return guest;
    }

    @Test
    void individualParticipant_guestBacked_resolvesToGuestParticipant() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);
        stubGame(2L, SportType.TENNIS, ParticipationType.INDIVIDUAL);

        IndividualParticipant individual = new IndividualParticipant();
        individual.setId(20L);
        IndividualParticipantGraphQLDto individualDto = new IndividualParticipantGraphQLDto();
        individualDto.setId(20L);
        individualDto.setGuestParticipantId(500L);
        individualDto.setSportType(SportType.TENNIS);

        when(gameParticipantService.getIndividualParticipantsByGameId(eq(2L), any(Scrollable.class), eq(principal)))
                .thenReturn(Window.from(List.of(individual), ScrollPosition::offset, false));
        when(conversionService.convert(individual, IndividualParticipantGraphQLDto.class))
                .thenReturn(individualDto);
        GuestParticipant guest = stubGuest(500L, "Dave", 2L);
        when(gameParticipantService.getGuestParticipants(Set.of(500L))).thenReturn(List.of(guest));

        graphQlTester
                .document("""
                        query {
                          game(id: 2) {
                            participants(first: 10) {
                              edges {
                                node {
                                  ... on IndividualParticipant {
                                    participant {
                                      __typename
                                      ... on GuestParticipant { id displayName }
                                    }
                                  }
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.participants.edges[0].node.participant.__typename")
                .entity(String.class)
                .isEqualTo("GuestParticipant")
                .path("game.participants.edges[0].node.participant.id")
                .entity(String.class)
                .isEqualTo("500")
                .path("game.participants.edges[0].node.participant.displayName")
                .entity(String.class)
                .isEqualTo("Dave");
    }

    @Test
    void teamInstanceGuests_andGuestAddedBy_resolve() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(1L);
        stubGame(1L, SportType.BASKETBALL, ParticipationType.TEAM);

        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(10L);
        TeamInstanceGraphQLDto teamInstanceDto = new TeamInstanceGraphQLDto();
        teamInstanceDto.setId(10L);
        teamInstanceDto.setSportType(SportType.BASKETBALL);
        when(gameParticipantService.getTeamInstancesByGameId(eq(1L), any(Scrollable.class), eq(principal)))
                .thenReturn(Window.from(List.of(teamInstance), ScrollPosition::offset, false));
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);
        GuestParticipant guest = stubGuest(500L, "Dave", 7L);
        when(gameParticipantService.getGuestsInTeamInstances(Set.of(10L))).thenReturn(Map.of(10L, List.of(guest)));

        PlaygroundUser adder = new PlaygroundUser();
        adder.setId(7L);
        UserGraphQLDto adderDto = new UserGraphQLDto();
        adderDto.setId(7L);
        when(playgroundUserService.getUsers(eq(Set.of(7L)), any(Scrollable.class), any()))
                .thenReturn(Window.from(List.of(adder), ScrollPosition::offset, false));
        when(conversionService.convert(adder, UserGraphQLDto.class)).thenReturn(adderDto);

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            participants(first: 10) {
                              edges {
                                node {
                                  ... on TeamInstance {
                                    guests { id displayName addedBy { id } }
                                  }
                                }
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.participants.edges[0].node.guests[0].id")
                .entity(String.class)
                .isEqualTo("500")
                .path("game.participants.edges[0].node.guests[0].displayName")
                .entity(String.class)
                .isEqualTo("Dave")
                .path("game.participants.edges[0].node.guests[0].addedBy.id")
                .entity(String.class)
                .isEqualTo("7");
    }

    @Test
    void guestAddedBy_blockedAdder_isNull() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubBlockedUser(1L, 7L);
        stubTeamWithGuests(1L, 10L, principal, stubGuest(500L, "Dave", 7L), stubGuest(501L, "Eve", 8L));
        List<PlaygroundUser> adders = List.of(stubUser(7L, "Ann"), stubUser(8L, "Bo"));
        when(playgroundUserService.getUsers(any(), any(Scrollable.class), any()))
                .thenAnswer(invocation -> {
                    Set<Long> requested = invocation.getArgument(0);
                    return Window.from(
                            adders.stream()
                                    .filter(adder -> requested.contains(adder.getId()))
                                    .toList(),
                            ScrollPosition::offset,
                            false);
                });

        graphQlTester
                .document(GUESTS_ADDED_BY_QUERY)
                .execute()
                .errors()
                .verify()
                .path("game.participants.edges[0].node.guests[0].addedBy")
                .valueIsNull()
                .path("game.participants.edges[0].node.guests[1].addedBy.id")
                .entity(String.class)
                .isEqualTo("8");
        verify(playgroundUserService).getUsers(eq(Set.of(8L)), any(Scrollable.class), eq(principal));
    }

    @Test
    void guestAddedBy_everyAdderHidden_getUsersNotCalled() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubBlockedUser(1L, 7L);
        stubTeamWithGuests(1L, 10L, principal, stubGuest(500L, "Dave", 7L));

        graphQlTester
                .document(GUESTS_ADDED_BY_QUERY)
                .execute()
                .errors()
                .verify()
                .path("game.participants.edges[0].node.guests[0].addedBy")
                .valueIsNull();
        verifyNoInteractions(playgroundUserService);
    }

    private void stubTeamWithGuests(
            Long gameId, Long teamId, PlaygroundPrincipal principal, GuestParticipant... guests) {
        stubTeam(gameId, teamId, principal);
        when(gameParticipantService.getGuestsInTeamInstances(Set.of(teamId)))
                .thenReturn(Map.of(teamId, List.of(guests)));
    }

    @Test
    void participant_blockedUser_isHiddenUser() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubBlockedUser(1L, 9L);
        stubSinglesGame(2L, principal, singlesSide(20L, 2L, 9L), singlesSide(21L, 2L, 1L));
        PlaygroundUser blocked = stubUser(9L, "Bo");
        PlaygroundUser self = stubUser(1L, "Ann");
        when(playgroundUserService.getUsers(any(), any(Scrollable.class), any()))
                .thenReturn(Window.from(List.of(blocked, self), ScrollPosition::offset, false));

        graphQlTester
                .document(SINGLES_QUERY.formatted(2))
                .execute()
                .errors()
                .verify()
                .path("game.participants.edges[*].node.participant.__typename")
                .entityList(String.class)
                .containsExactly("HiddenUser", "User")
                .path("game.participants.edges[1].node.participant.firstName")
                .entity(String.class)
                .isEqualTo("Ann");
    }

    @Test
    void participant_handleIsComputedFromTheGameId() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubBlockedUser(1L, 7L);
        stubSinglesGame(9L, principal, singlesSide(5L, 9L, 7L));
        PlaygroundUser blocked = stubUser(7L, "Ann");
        when(playgroundUserService.getUsers(eq(Set.of(7L)), any(Scrollable.class), eq(principal)))
                .thenReturn(Window.from(List.of(blocked), ScrollPosition::offset, false));

        String handle = graphQlTester
                .document(SINGLES_QUERY.formatted(9))
                .execute()
                .path("game.participants.edges[0].node.participant.id")
                .entity(String.class)
                .get();

        assertThat(handle.equals(expectedHandle(7L, 9L, principal)))
                .as("handle computed from the game id")
                .isTrue();
        assertThat(handle.equals(expectedHandle(7L, 5L, principal)))
                .as("handle computed from the participant id")
                .isFalse();
    }

    @Test
    void participant_guest_unchanged_whenTheViewerHasBlocks() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);
        stubBlockedUser(2L, 500L);
        stubGame(2L, SportType.TENNIS, ParticipationType.INDIVIDUAL);

        IndividualParticipant individual = new IndividualParticipant();
        individual.setId(20L);
        IndividualParticipantGraphQLDto individualDto = new IndividualParticipantGraphQLDto();
        individualDto.setId(20L);
        individualDto.setGuestParticipantId(500L);
        individualDto.setSportType(SportType.TENNIS);
        when(gameParticipantService.getIndividualParticipantsByGameId(eq(2L), any(Scrollable.class), eq(principal)))
                .thenReturn(Window.from(List.of(individual), ScrollPosition::offset, false));
        when(conversionService.convert(individual, IndividualParticipantGraphQLDto.class))
                .thenReturn(individualDto);
        GuestParticipant guest = stubGuest(500L, "Dave", 500L);
        when(gameParticipantService.getGuestParticipants(Set.of(500L))).thenReturn(List.of(guest));

        graphQlTester
                .document("""
                        query {
                          game(id: 2) {
                            participants(first: 10) {
                              edges { node { ... on IndividualParticipant {
                                participant { __typename ... on GuestParticipant { id displayName } }
                              } } }
                            }
                          }
                        }
                        """)
                .execute()
                .errors()
                .verify()
                .path("game.participants.edges[0].node.participant.__typename")
                .entity(String.class)
                .isEqualTo("GuestParticipant")
                .path("game.participants.edges[0].node.participant.displayName")
                .entity(String.class)
                .isEqualTo("Dave");
        verifyNoInteractions(playgroundUserService);
    }

    private IndividualParticipant singlesSide(Long id, Long gameId, Long userId) {
        Game game = new Game();
        game.setId(gameId);
        IndividualParticipant side = new IndividualParticipant();
        side.setId(id);
        side.setGame(game);
        side.setUserId(userId);
        return side;
    }

    private void stubSinglesGame(Long gameId, PlaygroundPrincipal principal, IndividualParticipant... sides) {
        stubGame(gameId, SportType.TENNIS, ParticipationType.INDIVIDUAL);
        when(gameParticipantService.getIndividualParticipantsByGameId(eq(gameId), any(Scrollable.class), eq(principal)))
                .thenReturn(Window.from(List.of(sides), ScrollPosition::offset, false));
        IndividualParticipantToIndividualParticipantGraphQLDto converter =
                new IndividualParticipantToIndividualParticipantGraphQLDto();
        for (IndividualParticipant side : sides) {
            when(conversionService.convert(side, IndividualParticipantGraphQLDto.class))
                    .thenReturn(converter.convert(side));
        }
    }

    @Test
    void teamInstanceWithoutGuests_resolvesEmptyList() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubGame(1L, SportType.BASKETBALL, ParticipationType.TEAM);

        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(10L);
        TeamInstanceGraphQLDto teamInstanceDto = new TeamInstanceGraphQLDto();
        teamInstanceDto.setId(10L);
        teamInstanceDto.setSportType(SportType.BASKETBALL);
        when(gameParticipantService.getTeamInstancesByGameId(eq(1L), any(Scrollable.class), eq(principal)))
                .thenReturn(Window.from(List.of(teamInstance), ScrollPosition::offset, false));
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);
        when(gameParticipantService.getGuestsInTeamInstances(Set.of(10L))).thenReturn(Map.of());

        graphQlTester
                .document("""
                        query {
                          game(id: 1) {
                            participants(first: 10) {
                              edges { node { ... on TeamInstance { guests { id } } } }
                            }
                          }
                        }
                        """)
                .execute()
                .path("game.participants.edges[0].node.guests")
                .entityList(Object.class)
                .hasSize(0);
    }

    @Test
    void selfRemovedUsers_plannedGame_emptyWithoutAServiceCall() {
        setAuthentication(TestConstants.principal(1L));
        stubGame(1L, SportType.BASKETBALL, ParticipationType.TEAM);

        graphQlTester
                .document("query { game(id: 1) { selfRemovedUsers { id } } }")
                .execute()
                .path("game.selfRemovedUsers")
                .entityList(Object.class)
                .hasSize(0);
        verify(gameParticipantService, never()).getSelfRemovedUserIds(any(), any());
        verifyNoInteractions(playgroundUserService);
    }

    @Test
    void selfRemovedUsers_blockedUser_isLeftOut() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubBlockedUser(1L, 9L);
        stubGame(1L, SportType.BASKETBALL, ParticipationType.TEAM)
                .setRecording(new GameRecordingGraphQLDto(1L, 1L, Instant.parse("2026-03-10T10:00:00Z")));
        when(gameParticipantService.getSelfRemovedUserIds(Set.of(1L), principal))
                .thenReturn(Map.of(1L, List.of(7L, 9L)));
        PlaygroundUser kept = new PlaygroundUser();
        kept.setId(7L);
        UserGraphQLDto keptDto = new UserGraphQLDto();
        keptDto.setId(7L);
        keptDto.setUsername("ann");
        keptDto.setDisplayName("Ann");
        when(conversionService.convert(kept, UserGraphQLDto.class)).thenReturn(keptDto);
        when(playgroundUserService.getUsers(eq(Set.of(7L)), any(Scrollable.class), eq(principal)))
                .thenReturn(Window.from(List.of(kept), ScrollPosition::offset, false));

        graphQlTester
                .document("query { game(id: 1) { selfRemovedUsers { id username displayName } } }")
                .execute()
                .errors()
                .verify()
                .path("game.selfRemovedUsers[*].id")
                .entityList(String.class)
                .containsExactly("7");
        verify(playgroundUserService).getUsers(eq(Set.of(7L)), any(Scrollable.class), eq(principal));
    }

    @Test
    void selfRemovedUsers_threeLeavers_allReturnedAscending_fromOneWindowAsLargeAsTheIds() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(1L);
        stubGame(1L, SportType.BASKETBALL, ParticipationType.TEAM)
                .setRecording(new GameRecordingGraphQLDto(1L, 1L, Instant.parse("2026-03-10T10:00:00Z")));
        when(gameParticipantService.getSelfRemovedUserIds(Set.of(1L), principal))
                .thenReturn(Map.of(1L, List.of(5L, 7L, 9L)));
        List<PlaygroundUser> users = List.of(stubUser(5L, "Ann"), stubUser(7L, "Bo"), stubUser(9L, "Cy"));
        when(playgroundUserService.getUsers(eq(Set.of(5L, 7L, 9L)), any(Scrollable.class), eq(principal)))
                .thenAnswer(invocation -> {
                    int size = invocation.<Scrollable>getArgument(1).limit().max();
                    return Window.from(
                            users.subList(0, Math.min(size, users.size())),
                            ScrollPosition::offset,
                            size < users.size());
                });

        graphQlTester
                .document("query { game(id: 1) { selfRemovedUsers { id } } }")
                .execute()
                .path("game.selfRemovedUsers[*].id")
                .entityList(String.class)
                .containsExactly("5", "7", "9");
        ArgumentCaptor<Scrollable> window = ArgumentCaptor.forClass(Scrollable.class);
        verify(playgroundUserService).getUsers(eq(Set.of(5L, 7L, 9L)), window.capture(), eq(principal));
        assertThat(window.getValue().limit().max()).isEqualTo(3);
    }

    private PlaygroundUser stubUser(Long id, String firstName) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        UserGraphQLDto userDto = new UserGraphQLDto();
        userDto.setId(id);
        userDto.setFirstName(firstName);
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(userDto);
        return user;
    }

    @Test
    void roster_blockedMember_isHiddenUserLast_withTheExpectedHandle() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubBlockedUser(1L, 9L);
        stubTeamWithRoster(1L, 10L, principal, stubUser(9L, "Bo"), stubUser(7L, "Ann"));

        GraphQlTester.Response response =
                graphQlTester.document(ROSTER_QUERY.formatted(1)).execute();

        response.path("game.participants.edges[0].node.roster[*].__typename")
                .entityList(String.class)
                .containsExactly("User", "HiddenUser")
                .path("game.participants.edges[0].node.roster[0].firstName")
                .entity(String.class)
                .isEqualTo("Ann");
        String handle = response.path("game.participants.edges[0].node.roster[1].id")
                .entity(String.class)
                .get();
        assertThat(handle.equals(expectedHandle(9L, 1L, principal)))
                .as("hidden entry carries the expected handle")
                .isTrue();
        verify(gameParticipantService).getRosterInTeamInstances(Set.of(10L), principal);
    }

    @Test
    void roster_handleIsComputedFromTheGameId_notTheTeamId() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubBlockedUser(1L, 7L);
        stubTeamWithRoster(9L, 5L, principal, stubUser(7L, "Ann"));

        String handle = graphQlTester
                .document(ROSTER_QUERY.formatted(9))
                .execute()
                .path("game.participants.edges[0].node.roster[0].id")
                .entity(String.class)
                .get();

        assertThat(handle.equals(expectedHandle(7L, 9L, principal)))
                .as("handle computed from the game id")
                .isTrue();
        assertThat(handle.equals(expectedHandle(7L, 5L, principal)))
                .as("handle computed from the team id")
                .isFalse();
    }

    @Test
    void roster_noContext_everyoneIsAUser() {
        SecurityContextHolder.getContext()
                .setAuthentication(new AnonymousAuthenticationToken(
                        "anonymous", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        stubTeamWithRoster(1L, 10L, null, stubUser(9L, "Bo"), stubUser(7L, "Ann"));

        graphQlTester
                .document(ROSTER_QUERY.formatted(1))
                .execute()
                .path("game.participants.edges[0].node.roster[*].__typename")
                .entityList(String.class)
                .containsExactly("User", "User")
                .path("game.participants.edges[0].node.roster[*].firstName")
                .entityList(String.class)
                .containsExactly("Bo", "Ann");
    }

    private void stubTeamWithRoster(
            Long gameId, Long teamId, PlaygroundPrincipal principal, PlaygroundUser... members) {
        stubTeam(gameId, teamId, principal);
        when(gameParticipantService.getRosterInTeamInstances(Set.of(teamId), principal))
                .thenReturn(Map.of(teamId, List.of(members)));
    }

    private void stubTeam(Long gameId, Long teamId, PlaygroundPrincipal principal) {
        stubGame(gameId, SportType.BASKETBALL, ParticipationType.TEAM);
        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(teamId);
        TeamInstanceGraphQLDto teamInstanceDto = new TeamInstanceGraphQLDto();
        teamInstanceDto.setId(teamId);
        teamInstanceDto.setGameId(gameId);
        teamInstanceDto.setSportType(SportType.BASKETBALL);
        when(gameParticipantService.getTeamInstancesByGameId(eq(gameId), any(Scrollable.class), eq(principal)))
                .thenReturn(Window.from(List.of(teamInstance), ScrollPosition::offset, false));
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);
    }

    private String expectedHandle(Long userId, Long gameId, PlaygroundPrincipal viewer) {
        UserGraphQLDto user = new UserGraphQLDto();
        user.setId(userId);
        Object entry =
                hiddenUsers.onGame(user, gameId, viewer, new BlockedUserContextImpl(viewer.id(), userBlockRepository));
        return ((HiddenUserGraphQLDto) entry).id();
    }

    @Test
    void addGuestToTeamInstance_returnsResponse() {
        var principal = TestConstants.principal(9L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);
        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(10L);
        teamInstance.setGame(game);
        TeamInstanceGraphQLDto teamInstanceDto = new TeamInstanceGraphQLDto();
        teamInstanceDto.setId(10L);
        teamInstanceDto.setSportType(SportType.BASKETBALL);

        when(gameParticipantService.addGuestToTeamInstance(eq(10L), eq("Dave"), eq(principal)))
                .thenReturn(teamInstance);
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(Window.from(List.of(game), ScrollPosition::offset, false));

        graphQlTester
                .document("""
                        mutation {
                          addGuestToTeamInstance(input: { teamInstanceId: 10, displayName: "Dave" }) {
                            ... on AddGuestToTeamInstanceResponse { teamInstance { id } }
                          }
                        }
                        """)
                .execute()
                .path("addGuestToTeamInstance.teamInstance.id")
                .entity(String.class)
                .isEqualTo("10");
    }

    @Test
    void addGuestToTeamInstance_returnsTeamInstanceNotFoundError() {
        var principal = TestConstants.principal(9L);
        setAuthentication(principal);

        when(gameParticipantService.addGuestToTeamInstance(eq(99L), eq("Dave"), eq(principal)))
                .thenThrow(new ResourceNotFoundException("team-instance", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          addGuestToTeamInstance(input: { teamInstanceId: 99, displayName: "Dave" }) {
                            ... on TeamInstanceNotFoundError { teamInstanceId }
                          }
                        }
                        """)
                .execute()
                .path("addGuestToTeamInstance.teamInstanceId")
                .entity(String.class)
                .isEqualTo("99");
    }

    @Test
    void addUserToTeamInstance_returnsTeamInstanceNotFoundError() {
        var principal = TestConstants.principal(10L);
        setAuthentication(principal);

        when(userRosterCommands.addUserToTeamInstance(eq(99L), anyLong(), eq(principal)))
                .thenThrow(new ResourceNotFoundException("team-instance", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          addUserToTeamInstance(input: { teamInstanceId: 99, userId: 1 }) {
                            ... on TeamInstanceNotFoundError {
                              message
                              teamInstanceId
                            }
                          }
                        }
                        """)
                .execute()
                .path("addUserToTeamInstance.message")
                .entity(String.class)
                .matches(msg -> msg.contains("team-instance"))
                .path("addUserToTeamInstance.teamInstanceId")
                .entity(String.class)
                .isEqualTo("99");
    }

    @Test
    void addUserToTeamInstance_accessDenied_isTopLevelForbidden() {
        var principal = TestConstants.principal(10L);
        setAuthentication(principal);
        when(userRosterCommands.addUserToTeamInstance(eq(10L), eq(1L), eq(principal)))
                .thenThrow(new AccessDeniedException("User cannot ADD_USER on team-instance"));

        graphQlTester
                .document("mutation { addUserToTeamInstance(input: { teamInstanceId: 10, userId: 1 }) { __typename } }")
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "FORBIDDEN".equals(error.getErrorType().toString()));
    }

    @Test
    void addGameParticipants_individuals_callsAddIndividualParticipantsOnce() {
        var principal = TestConstants.principal(4L);
        setAuthentication(principal);
        stubSportTypeLookup(principal);
        IndividualParticipant first = new IndividualParticipant();
        IndividualParticipant second = new IndividualParticipant();
        IndividualParticipantGraphQLDto firstDto = new IndividualParticipantGraphQLDto();
        firstDto.setId(20L);
        IndividualParticipantGraphQLDto secondDto = new IndividualParticipantGraphQLDto();
        secondDto.setId(21L);
        when(userRosterCommands.addIndividualParticipants(eq(7L), eq(Set.of(100L, 101L)), eq(principal)))
                .thenReturn(List.of(first, second));
        when(conversionService.convert(first, IndividualParticipantGraphQLDto.class))
                .thenReturn(firstDto);
        when(conversionService.convert(second, IndividualParticipantGraphQLDto.class))
                .thenReturn(secondDto);

        graphQlTester
                .document("""
                        mutation {
                          addGameParticipants(input: { individuals: { gameId: 7, userIds: [100, 101] } }) {
                            ... on AddGameParticipantsResponse {
                              participants { ... on IndividualParticipant { id } }
                            }
                          }
                        }
                        """)
                .execute()
                .path("addGameParticipants.participants[*].id")
                .entityList(String.class)
                .containsExactly("20", "21");
        verify(userRosterCommands).addIndividualParticipants(eq(7L), eq(Set.of(100L, 101L)), eq(principal));
        verifyNoInteractions(gameParticipantService);
    }

    @Test
    void removeUserFromTeamInstance_returnsResponse() {
        var principal = TestConstants.principal(11L);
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

        when(gameParticipantService.removeUserFromTeamInstance(eq(10L), eq(1L), eq(principal)))
                .thenReturn(teamInstance);
        when(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .thenReturn(teamInstanceDto);
        when(gameService.getGames(any(Set.class), any(Scrollable.class), eq(principal), any()))
                .thenReturn(gameWindow);

        graphQlTester
                .document("""
                        mutation {
                          removeUserFromTeamInstance(input: { teamInstanceId: 10, userId: 1 }) {
                            ... on RemoveUserFromTeamInstanceResponse {
                              teamInstance {
                                id
                                name
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("removeUserFromTeamInstance.teamInstance.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("removeUserFromTeamInstance.teamInstance.name")
                .entity(String.class)
                .isEqualTo("Team A");
    }
}
