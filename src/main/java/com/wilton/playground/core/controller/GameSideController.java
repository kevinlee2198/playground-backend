package com.wilton.playground.core.controller;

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
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final AthletesAsShown athletesAsShown;

    @Autowired
    GameSideController(
            GameSideService gameSideService, UserRosterCommands userRosterCommands, AthletesAsShown athletesAsShown) {
        this.gameSideService = gameSideService;
        this.userRosterCommands = userRosterCommands;
        this.athletesAsShown = athletesAsShown;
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
            List<GameAthlete> athletes = athletesBySideId.getOrDefault(side.id(), List.of());
            result.put(side, athletesAsShown.inOrder(athletes, blockedUserContext));
        }
        return result;
    }

    @BatchMapping(typeName = "GameAthlete", field = "person")
    public Map<GameAthleteGraphQLDto, PersonGraphQLDto> person(
            List<GameAthleteGraphQLDto> athletes,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return athletesAsShown.persons(athletes, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addSide(
            @Argument @Valid AddSideInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        AddSideRequest request = new AddSideRequest(
                input.requestId(), input.gameId(), input.name(), input.description(), input.userIds(), null);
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
                input.athlete().guestName(),
                input.athlete().guestId(),
                input.athlete().memberId(),
                input.token());
        GameSide side = userRosterCommands.addAthlete(request, principal);
        return new AddAthleteResponseGraphQLDto(side == null ? null : GameSideGraphQLDto.of(side));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object moveAthlete(
            @Argument MoveAthleteInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new MoveAthleteResponseGraphQLDto(GameSideGraphQLDto.of(
                gameSideService.moveAthlete(input.athleteId(), input.sideId(), input.token(), principal)));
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
        Map<Long, UserGraphQLDto> usersById = athletesAsShown.accounts(userIds, principal, blockedUserContext);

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
}
