package com.wilton.playground.core.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.AddAthleteInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddAthleteResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddSideInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddSideResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameAthleteGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSideGraphQLDto;
import com.wilton.playground.core.controller.dto.MoveAthleteInputGraphQLDto;
import com.wilton.playground.core.controller.dto.MoveAthleteResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveAthletesInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveAthletesResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveSideInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveSideResponseGraphQLDto;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.AddSideRequest;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.ShownPerson;
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameSideController {
    private final GameSideService gameSideService;
    private final UserRosterCommands userRosterCommands;
    private final ConversionService conversionService;
    private final PlaygroundUserService playgroundUserService;
    private final PersonDisplay personDisplay;

    @Autowired
    GameSideController(
            GameSideService gameSideService,
            UserRosterCommands userRosterCommands,
            ConversionService conversionService,
            PlaygroundUserService playgroundUserService,
            PersonDisplay personDisplay) {
        this.gameSideService = gameSideService;
        this.userRosterCommands = userRosterCommands;
        this.conversionService = conversionService;
        this.playgroundUserService = playgroundUserService;
        this.personDisplay = personDisplay;
    }

    @BatchMapping(typeName = "Game", field = "sides")
    public Map<GameGraphQLDto, List<GameSideGraphQLDto>> sides(List<GameGraphQLDto> games) {
        Set<Long> gameIds = games.stream().map(GameGraphQLDto::getId).collect(Collectors.toSet());
        Map<Long, List<GameSide>> sidesByGameId = gameSideService.getSidesByGameIds(gameIds);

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
            List<GameSideGraphQLDto> sides, @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> sideIds = sides.stream().map(GameSideGraphQLDto::id).collect(Collectors.toSet());
        Map<Long, List<GameAthlete>> athletesBySideId = gameSideService.getAthletesBySideId(sideIds);

        Map<GameSideGraphQLDto, List<GameAthleteGraphQLDto>> result = new HashMap<>();
        for (GameSideGraphQLDto side : sides) {
            List<GameAthleteGraphQLDto> athletes = athletesBySideId.getOrDefault(side.id(), List.of()).stream()
                    .map(GameAthleteGraphQLDto::of)
                    .toList();
            Map<GameAthleteGraphQLDto, ShownPerson> inOrder =
                    personDisplay.inGame(athletes, athlete -> toShow(athlete, null), blockedUserContext);
            result.put(side, List.copyOf(inOrder.keySet()));
        }
        return result;
    }

    @BatchMapping(typeName = "GameAthlete", field = "person")
    public Map<GameAthleteGraphQLDto, PersonGraphQLDto> person(
            List<GameAthleteGraphQLDto> athletes,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        List<Long> accountIds = athletes.stream()
                .map(GameAthleteGraphQLDto::accountId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, UserGraphQLDto> accountsById =
                loadUsersById(PersonDisplay.shown(accountIds, blockedUserContext), principal);

        Map<GameAthleteGraphQLDto, PersonGraphQLDto> persons = new HashMap<>();
        personDisplay
                .inGame(athletes, athlete -> toShow(athlete, accountsById.get(athlete.accountId())), blockedUserContext)
                .forEach((athlete, shown) ->
                        persons.put(athlete, PersonGraphQLDto.of(shown, accountsById.get(shown.accountId()))));
        return persons;
    }

    private static PersonToShow toShow(GameAthleteGraphQLDto athlete, UserGraphQLDto account) {
        return new PersonToShow(
                athlete.typedName(), athlete.accountId(), account == null ? null : account.getDisplayName());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addSide(
            @Argument @Valid AddSideInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        AddSideRequest request = new AddSideRequest(
                input.requestId(), input.gameId(), input.name(), input.description(), input.userIds(), null, null);
        return new AddSideResponseGraphQLDto(GameSideGraphQLDto.of(userRosterCommands.addSide(request, principal)));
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
        return new AddAthleteResponseGraphQLDto(
                GameSideGraphQLDto.of(userRosterCommands.addAthlete(request, principal)));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object moveAthlete(
            @Argument MoveAthleteInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new MoveAthleteResponseGraphQLDto(
                GameSideGraphQLDto.of(gameSideService.moveAthlete(input.athleteId(), input.sideId(), principal)));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeAthletes(
            @Argument @Valid RemoveAthletesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        gameSideService.removeAthletes(input.gameId(), input.athleteIds(), principal);
        return new RemoveAthletesResponseGraphQLDto(input.gameId());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeSide(
            @Argument RemoveSideInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new RemoveSideResponseGraphQLDto(gameSideService.removeSide(input.id(), principal));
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
        Map<Long, List<Long>> userIdsByGameId = gameSideService.getSelfRemovedUserIds(recordedGameIds, principal);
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
}
