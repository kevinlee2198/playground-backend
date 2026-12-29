package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.AddAthleteInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddAthleteResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGuestToTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGuestToTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddSideInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddSideResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddUserToTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddUserToTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameAthleteGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSideGraphQLDto;
import com.wilton.playground.core.controller.dto.GuestParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveAthletesInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveAthletesResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveHiddenUserFromTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveHiddenUserFromTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveSideInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveSideResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveUserFromTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveUserFromTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveUsersFromTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveUsersFromTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameParticipantController {
    private final GameParticipantService gameParticipantService;
    private final UserRosterCommands userRosterCommands;
    private final GameService gameService;
    private final ConversionService conversionService;
    private final PlaygroundUserService playgroundUserService;
    private final PersonDisplay personDisplay;
    private final HiddenUsers hiddenUsers;

    @Autowired
    GameParticipantController(
            GameParticipantService gameParticipantService,
            UserRosterCommands userRosterCommands,
            GameService gameService,
            ConversionService conversionService,
            PlaygroundUserService playgroundUserService,
            PersonDisplay personDisplay,
            HiddenUsers hiddenUsers) {
        this.gameParticipantService = gameParticipantService;
        this.userRosterCommands = userRosterCommands;
        this.gameService = gameService;
        this.conversionService = conversionService;
        this.playgroundUserService = playgroundUserService;
        this.personDisplay = personDisplay;
        this.hiddenUsers = hiddenUsers;
    }

    @SchemaMapping(typeName = "Game", field = "participants")
    public Window<GameParticipantGraphQLDto> participants(
            GameGraphQLDto game, ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("sideNumber").ascending();

        Scrollable scrollable = new Scrollable(position, limit, sort);

        Window<GameSide> sides = gameParticipantService.getSidesByGameId(game.getId(), scrollable, principal);
        return sides.map(side -> ParticipationType.TEAM == game.getParticipationType()
                ? teamOf(side, game.getSportType())
                : singlesPlayerOf(side, game.getSportType()));
    }

    @BatchMapping(typeName = "Game", field = "sides")
    public Map<GameGraphQLDto, List<GameSideGraphQLDto>> sides(List<GameGraphQLDto> games) {
        Set<Long> gameIds = games.stream().map(GameGraphQLDto::getId).collect(Collectors.toSet());
        Map<Long, List<GameSide>> sidesByGameId = gameParticipantService.getSidesByGameIds(gameIds);

        Map<GameGraphQLDto, List<GameSideGraphQLDto>> result = new HashMap<>();
        for (GameGraphQLDto game : games) {
            result.put(
                    game,
                    sidesByGameId.getOrDefault(game.getId(), List.of()).stream()
                            .map(side -> GameSideGraphQLDto.of(side, game.getSportType()))
                            .toList());
        }
        return result;
    }

    @BatchMapping(typeName = "GameSide", field = "athletes")
    public Map<GameSideGraphQLDto, List<GameAthleteGraphQLDto>> athletes(
            List<GameSideGraphQLDto> sides,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> sideIds = sides.stream().map(GameSideGraphQLDto::id).collect(Collectors.toSet());
        Map<Long, List<GameAthlete>> athletesBySideId = gameParticipantService.getAthletesBySideId(sideIds);
        List<Long> accountIds = athletesBySideId.values().stream()
                .flatMap(List::stream)
                .map(athlete -> athlete.getPerson().getUserId())
                .filter(Objects::nonNull)
                .toList();
        Map<Long, UserGraphQLDto> accountsById =
                loadUsersById(PersonDisplay.shown(accountIds, blockedUserContext), principal);

        Map<GameSideGraphQLDto, List<GameAthleteGraphQLDto>> result = new HashMap<>();
        for (GameSideGraphQLDto side : sides) {
            result.put(
                    side,
                    athletesAsShown(
                            athletesBySideId.getOrDefault(side.id(), List.of()), accountsById, blockedUserContext));
        }
        return result;
    }

    private List<GameAthleteGraphQLDto> athletesAsShown(
            List<GameAthlete> athletes, Map<Long, UserGraphQLDto> accountsById, BlockedUserContext blockedUserContext) {
        List<GameAthleteGraphQLDto> asShown = new ArrayList<>(athletes.size());
        personDisplay
                .inGame(athletes, athlete -> toShow(athlete.getPerson(), accountsById), blockedUserContext)
                .forEach((athlete, shown) -> asShown.add(new GameAthleteGraphQLDto(
                        athlete.getId(), new PersonGraphQLDto(shown.name(), accountsById.get(shown.accountId())))));
        return asShown;
    }

    private static PersonToShow toShow(Person person, Map<Long, UserGraphQLDto> accountsById) {
        UserGraphQLDto account = accountsById.get(person.getUserId());
        return new PersonToShow(
                person.getName(), person.getUserId(), account == null ? null : account.getDisplayName());
    }

    private TeamInstanceGraphQLDto teamOf(GameSide side, SportType sportType) {
        TeamInstanceGraphQLDto dto = conversionService.convert(side, TeamInstanceGraphQLDto.class);
        dto.setSportType(sportType);
        return dto;
    }

    private IndividualParticipantGraphQLDto singlesPlayerOf(GameSide side, SportType sportType) {
        IndividualParticipantGraphQLDto dto = conversionService.convert(side, IndividualParticipantGraphQLDto.class);
        dto.setSportType(sportType);
        return dto;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addSide(
            @Argument @Valid AddSideInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        CreateTeamInstanceRequest request = new CreateTeamInstanceRequest();
        request.setRequestId(input.requestId());
        request.setGameId(input.gameId());
        request.setName(input.name());
        request.setDescription(input.description());
        request.setUserIds(input.userIds());
        return new AddSideResponseGraphQLDto(shown(userRosterCommands.createTeamInstance(request, principal)));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addAthlete(
            @Argument AddAthleteInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        AddAthleteRequest request = new AddAthleteRequest(
                input.requestId(),
                input.gameId(),
                input.sideId(),
                input.athlete().userId(),
                input.athlete().guestName());
        return new AddAthleteResponseGraphQLDto(shown(userRosterCommands.addAthlete(request, principal)));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeAthletes(
            @Argument @Valid RemoveAthletesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        gameParticipantService.removeAthletes(input.gameId(), input.athleteIds(), principal);
        return new RemoveAthletesResponseGraphQLDto(input.gameId());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeSide(
            @Argument RemoveSideInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new RemoveSideResponseGraphQLDto(gameParticipantService.removeSide(input.id(), principal));
    }

    private static GameSideGraphQLDto shown(GameSide side) {
        return GameSideGraphQLDto.of(side, side.getGame().getSportType());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGameParticipant(
            @Argument @Valid AddGameParticipantInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameParticipantGraphQLDto participant;
        if (input.individual() != null) {
            CreateIndividualParticipantRequest request =
                    conversionService.convert(input.individual(), CreateIndividualParticipantRequest.class);
            GameSide side = userRosterCommands.addIndividualParticipant(request, principal);
            participant = singlesPlayerOf(side, getSportType(input.individual().gameId(), principal));
        } else {
            CreateTeamInstanceRequest request =
                    conversionService.convert(input.teamInstance(), CreateTeamInstanceRequest.class);
            GameSide side = userRosterCommands.createTeamInstance(request, principal);
            participant = teamOf(side, getSportType(input.teamInstance().gameId(), principal));
        }
        return new AddGameParticipantResponseGraphQLDto(participant);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addUserToTeamInstance(
            @Argument AddUserToTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameSide side = userRosterCommands.addUserToTeamInstance(input.teamInstanceId(), input.userId(), principal);
        return new AddUserToTeamInstanceResponseGraphQLDto(teamOf(side, principal));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGuestToTeamInstance(
            @Argument AddGuestToTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameSide side =
                gameParticipantService.addGuestToTeamInstance(input.teamInstanceId(), input.displayName(), principal);
        return new AddGuestToTeamInstanceResponseGraphQLDto(teamOf(side, principal));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeUserFromTeamInstance(
            @Argument RemoveUserFromTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameSide side =
                gameParticipantService.removeUserFromTeamInstance(input.teamInstanceId(), input.userId(), principal);
        return new RemoveUserFromTeamInstanceResponseGraphQLDto(teamOf(side, principal));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeHiddenUserFromTeamInstance(
            @Argument RemoveHiddenUserFromTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameSide side = gameParticipantService.removeHiddenUserFromTeamInstance(
                input.teamInstanceId(), input.hiddenUserId(), principal);
        return new RemoveHiddenUserFromTeamInstanceResponseGraphQLDto(teamOf(side, principal));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeUsersFromTeamInstance(
            @Argument @Valid RemoveUsersFromTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameSide side =
                gameParticipantService.removeUsersFromTeamInstance(input.teamInstanceId(), input.userIds(), principal);
        return new RemoveUsersFromTeamInstanceResponseGraphQLDto(teamOf(side, principal));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGameParticipant(
            @Argument RemoveGameParticipantInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        if (input.individual() != null) {
            Long id = input.individual().id();
            gameParticipantService
                    .deleteIndividualParticipant(id, principal)
                    .orElseThrow(() -> new ResourceNotFoundException("individual-participant", "id", id));
            return new RemoveGameParticipantResponseGraphQLDto(id);
        }
        Long id = input.teamInstance().id();
        gameParticipantService
                .deleteTeamInstance(id, principal)
                .orElseThrow(() -> new ResourceNotFoundException("team-instance", "id", id));
        return new RemoveGameParticipantResponseGraphQLDto(id);
    }

    private TeamInstanceGraphQLDto teamOf(GameSide side, PlaygroundPrincipal principal) {
        return teamOf(side, getSportType(side.getGame().getId(), principal));
    }

    private SportType getSportType(Long gameId, PlaygroundPrincipal principal) {
        return gameService.getGames(Set.of(gameId), Scrollable.ofSize(1), principal).stream()
                .findFirst()
                .map(Game::getSportType)
                .orElse(null);
    }

    @BatchMapping(typeName = "IndividualParticipant", field = "participant")
    public Map<IndividualParticipantGraphQLDto, Object> participant(
            List<IndividualParticipantGraphQLDto> individualParticipants,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> sideIds = individualParticipants.stream()
                .map(IndividualParticipantGraphQLDto::getId)
                .collect(Collectors.toSet());
        Map<Long, List<PlaygroundUser>> rosterBySideId = gameParticipantService.getRosterBySideId(sideIds, principal);
        Set<Long> sideIdsWithoutAUser = sideIds.stream()
                .filter(sideId -> rosterBySideId.getOrDefault(sideId, List.of()).isEmpty())
                .collect(Collectors.toSet());
        Map<Long, List<Person>> guestsBySideId = sideIdsWithoutAUser.isEmpty()
                ? Map.of()
                : gameParticipantService.getGuestsBySideId(sideIdsWithoutAUser);

        Map<IndividualParticipantGraphQLDto, Object> response = new HashMap<>();
        for (IndividualParticipantGraphQLDto side : individualParticipants) {
            for (PlaygroundUser user : rosterBySideId.getOrDefault(side.getId(), List.of())) {
                UserGraphQLDto userDto = conversionService.convert(user, UserGraphQLDto.class);
                response.put(side, hiddenUsers.onGame(userDto, side.getGameId(), principal, blockedUserContext));
            }
            guestsAsShown(guestsBySideId.getOrDefault(side.getId(), List.of()), blockedUserContext)
                    .forEach(guest -> response.put(side, guest));
        }
        return response;
    }

    private List<GuestParticipantGraphQLDto> guestsAsShown(List<Person> guests, BlockedUserContext blockedUserContext) {
        List<GuestParticipantGraphQLDto> asShown = new ArrayList<>(guests.size());
        personDisplay
                .inGame(guests, guest -> new PersonToShow(guest.getName(), guest.getUserId(), null), blockedUserContext)
                .forEach((guest, shown) -> asShown.add(
                        new GuestParticipantGraphQLDto(guest.getId(), shown.name(), guest.getAddedByUserId(), null)));
        return asShown;
    }

    @BatchMapping(typeName = "Game", field = "selfRemovedUsers")
    public Map<GameGraphQLDto, List<UserGraphQLDto>> selfRemovedUsers(
            List<GameGraphQLDto> games,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<GameGraphQLDto, List<UserGraphQLDto>> result = new HashMap<>();
        Set<Long> recordedGameIds = new HashSet<>();
        for (GameGraphQLDto game : games) {
            result.put(game, List.of());
            if (game.getRecording() != null) {
                recordedGameIds.add(game.getId());
            }
        }
        if (recordedGameIds.isEmpty()) {
            return result;
        }
        Map<Long, List<Long>> userIdsByGameId =
                gameParticipantService.getSelfRemovedUserIds(recordedGameIds, principal);
        if (userIdsByGameId.isEmpty()) {
            return result;
        }

        Set<Long> userIds = new HashSet<>();
        userIdsByGameId.values().forEach(userIds::addAll);
        Map<Long, UserGraphQLDto> usersById =
                loadUsersById(PersonDisplay.shown(userIds, blockedUserContext), principal);

        for (GameGraphQLDto game : games) {
            List<Long> gameUserIds = userIdsByGameId.get(game.getId());
            if (gameUserIds != null) {
                result.put(
                        game,
                        gameUserIds.stream()
                                .map(usersById::get)
                                .filter(Objects::nonNull)
                                .toList());
            }
        }
        return result;
    }

    @BatchMapping(typeName = "TeamInstance", field = "guests")
    public Map<TeamInstanceGraphQLDto, List<GuestParticipantGraphQLDto>> teamInstanceGuests(
            List<TeamInstanceGraphQLDto> teamInstances,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> teamInstanceIds =
                teamInstances.stream().map(TeamInstanceGraphQLDto::getId).collect(Collectors.toSet());
        Map<Long, List<Person>> guestsByTeamInstanceId = gameParticipantService.getGuestsBySideId(teamInstanceIds);

        Map<TeamInstanceGraphQLDto, List<GuestParticipantGraphQLDto>> result = new HashMap<>();
        for (TeamInstanceGraphQLDto teamInstance : teamInstances) {
            result.put(
                    teamInstance,
                    guestsAsShown(
                            guestsByTeamInstanceId.getOrDefault(teamInstance.getId(), List.of()), blockedUserContext));
        }
        return result;
    }

    @BatchMapping(typeName = "GuestParticipant", field = "addedBy")
    public Map<GuestParticipantGraphQLDto, UserGraphQLDto> guestAddedBy(
            List<GuestParticipantGraphQLDto> guests,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> userIds = PersonDisplay.shown(
                guests.stream().map(GuestParticipantGraphQLDto::addedByUserId).toList(), blockedUserContext);
        Map<Long, UserGraphQLDto> usersById = loadUsersById(userIds, principal);

        Map<GuestParticipantGraphQLDto, UserGraphQLDto> result = new HashMap<>();
        for (GuestParticipantGraphQLDto guest : guests) {
            result.put(guest, usersById.get(guest.addedByUserId()));
        }
        return result;
    }

    private Map<Long, UserGraphQLDto> loadUsersById(Set<Long> userIds, PlaygroundPrincipal principal) {
        Map<Long, UserGraphQLDto> usersById = new HashMap<>();
        if (userIds.isEmpty()) {
            return usersById;
        }
        for (PlaygroundUser user :
                playgroundUserService.getUsers(userIds, Scrollable.ofSize(userIds.size()), principal)) {
            usersById.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
        }
        return usersById;
    }

    @BatchMapping(typeName = "TeamInstance", field = "roster")
    public Map<TeamInstanceGraphQLDto, List<Object>> roster(
            List<TeamInstanceGraphQLDto> teamInstances,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> teamInstanceIds =
                teamInstances.stream().map(TeamInstanceGraphQLDto::getId).collect(Collectors.toSet());

        Map<Long, List<PlaygroundUser>> rosterByTeamInstanceId =
                gameParticipantService.getRosterBySideId(teamInstanceIds, principal);

        Map<TeamInstanceGraphQLDto, List<Object>> result = new HashMap<>();
        for (TeamInstanceGraphQLDto teamInstance : teamInstances) {
            List<PlaygroundUser> users =
                    rosterByTeamInstanceId.getOrDefault(teamInstance.getId(), Collections.emptyList());
            List<UserGraphQLDto> userDtos = users.stream()
                    .map(user -> conversionService.convert(user, UserGraphQLDto.class))
                    .toList();
            result.put(
                    teamInstance,
                    hiddenUsers.playersOnGame(userDtos, teamInstance.getGameId(), principal, blockedUserContext));
        }
        return result;
    }
}
