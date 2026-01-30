package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.AddGameParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameParticipantsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddGameParticipantsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddPlayerToTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddPlayerToTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.AddPlayersToTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.AddPlayersToTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemoveGameParticipantsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemovePlayerFromTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemovePlayerFromTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.RemovePlayersFromTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.RemovePlayersFromTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameParticipantsResponseGraphQLDto;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GameParticipantController {
    private static final Logger log = LoggerFactory.getLogger(GameParticipantController.class);

    private final GameParticipantService gameParticipantService;
    private final PlayerService playerService;
    private final ConversionService conversionService;

    @Autowired
    public GameParticipantController(
            GameParticipantService gameParticipantService,
            PlayerService playerService,
            ConversionService conversionService) {
        this.gameParticipantService = gameParticipantService;
        this.playerService = playerService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public AddGameParticipantResponseGraphQLDto addGameParticipant(
            @Argument AddGameParticipantInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {

        GameParticipantGraphQLDto participant;
        if (input.individual() != null) {
            CreateIndividualParticipantRequest request =
                    conversionService.convert(input.individual(), CreateIndividualParticipantRequest.class);
            IndividualParticipant individualParticipant =
                    gameParticipantService.createIndividualParticipant(request, principal);
            participant = conversionService.convert(individualParticipant, IndividualParticipantGraphQLDto.class);
        } else {
            CreateTeamInstanceRequest request =
                    conversionService.convert(input.teamInstance(), CreateTeamInstanceRequest.class);
            TeamInstance teamInstance = gameParticipantService.createTeamInstance(request, principal);
            participant = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
        }
        AddGameParticipantResponseGraphQLDto response = new AddGameParticipantResponseGraphQLDto();
        response.setParticipant(participant);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public AddGameParticipantsResponseGraphQLDto addGameParticipants(
            @Argument AddGameParticipantsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {

        List<GameParticipantGraphQLDto> participants = new ArrayList<>();

        if (input.teamInstances() != null) {
            List<CreateTeamInstanceRequest> requests = input.teamInstances().teamInstances().stream()
                    .map(dto -> conversionService.convert(dto, CreateTeamInstanceRequest.class))
                    .peek(req -> req.setGameId(input.teamInstances().gameId()))
                    .toList();
            List<TeamInstance> teamInstances = gameParticipantService.createTeamInstances(requests, principal);
            teamInstances.stream()
                    .map(savedTeamInstance ->
                            conversionService.convert(savedTeamInstance, TeamInstanceGraphQLDto.class))
                    .forEach(participants::add);
        } else {
            List<CreateIndividualParticipantRequest> requests = input.individuals().playerIds().stream()
                    .map(playerId -> {
                        CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
                        request.setPlayerId(playerId);
                        request.setGameId(input.individuals().gameId());
                        return request;
                    })
                    .toList();
            for (CreateIndividualParticipantRequest request : requests) {
                IndividualParticipant individualParticipant =
                        gameParticipantService.createIndividualParticipant(request, principal);
                participants.add(
                        conversionService.convert(individualParticipant, IndividualParticipantGraphQLDto.class));
            }
        }
        AddGameParticipantsResponseGraphQLDto response = new AddGameParticipantsResponseGraphQLDto();
        response.setParticipants(participants);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UpdateGameParticipantResponseGraphQLDto updateGameParticipant(
            @Argument UpdateGameParticipantInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameParticipantGraphQLDto participant = null;

        if (input.teamInstance() != null) {
            UpdateTeamInstanceRequest request =
                    conversionService.convert(input.teamInstance(), UpdateTeamInstanceRequest.class);
            TeamInstance teamInstance = gameParticipantService.updateTeamInstance(request, principal);
            participant = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
        }
        UpdateGameParticipantResponseGraphQLDto response = new UpdateGameParticipantResponseGraphQLDto();
        response.setParticipant(participant);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UpdateGameParticipantsResponseGraphQLDto updateGameParticipants(
            @Argument UpdateGameParticipantsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        List<GameParticipantGraphQLDto> participants = new ArrayList<>();

        if (input.teamInstances() != null) {
            List<UpdateTeamInstanceRequest> requests = input.teamInstances().teamInstances().stream()
                    .map(dto -> conversionService.convert(dto, UpdateTeamInstanceRequest.class))
                    .toList();
            List<TeamInstance> savedTeamInstances = gameParticipantService.updateTeamInstances(requests, principal);
            savedTeamInstances.stream()
                    .map(savedTeamInstance ->
                            conversionService.convert(savedTeamInstance, TeamInstanceGraphQLDto.class))
                    .map(dto -> (GameParticipantGraphQLDto) dto)
                    .forEach(participants::add);
        }
        UpdateGameParticipantsResponseGraphQLDto response = new UpdateGameParticipantsResponseGraphQLDto();
        response.setParticipants(participants);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public AddPlayerToTeamInstanceResponseGraphQLDto addPlayerToTeamInstance(
            @Argument AddPlayerToTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        TeamInstance teamInstance =
                gameParticipantService.addPlayerToTeamInstance(input.teamInstanceId(), input.playerId(), principal);
        AddPlayerToTeamInstanceResponseGraphQLDto response = new AddPlayerToTeamInstanceResponseGraphQLDto();
        response.setTeamInstance(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public AddPlayersToTeamInstanceResponseGraphQLDto addPlayersToTeamInstance(
            @Argument AddPlayersToTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        TeamInstance teamInstance =
                gameParticipantService.addPlayersToTeamInstance(input.teamInstanceId(), input.playerIds(), principal);
        AddPlayersToTeamInstanceResponseGraphQLDto response = new AddPlayersToTeamInstanceResponseGraphQLDto();
        response.setTeamInstance(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public RemovePlayerFromTeamInstanceResponseGraphQLDto removePlayerFromTeamInstance(
            @Argument RemovePlayerFromTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        TeamInstance teamInstance = gameParticipantService.removePlayerFromTeamInstance(
                input.teamInstanceId(), input.playerId(), principal);
        RemovePlayerFromTeamInstanceResponseGraphQLDto response = new RemovePlayerFromTeamInstanceResponseGraphQLDto();
        response.setTeamInstance(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public RemovePlayersFromTeamInstanceResponseGraphQLDto removePlayersFromTeamInstance(
            @Argument RemovePlayersFromTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        TeamInstance teamInstance = gameParticipantService.removePlayersFromTeamInstance(
                input.teamInstanceId(), input.playerIds(), principal);
        RemovePlayersFromTeamInstanceResponseGraphQLDto response =
                new RemovePlayersFromTeamInstanceResponseGraphQLDto();
        response.setTeamInstance(conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public RemoveGameParticipantResponseGraphQLDto removeGameParticipant(
            @Argument RemoveGameParticipantInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Long id = null;
        if (input.individual() != null) {
            Optional<IndividualParticipant> deleted = gameParticipantService.deleteIndividualParticipant(
                    input.individual().gameId(), input.individual().playerId(), principal);
            if (deleted.isPresent()) {
                id = deleted.get().getId();
            }
        } else {
            Optional<TeamInstance> deleted = gameParticipantService.deleteTeamInstance(
                    input.teamInstance().id(), principal);
            if (deleted.isPresent()) {
                id = deleted.get().getId();
            }
        }
        RemoveGameParticipantResponseGraphQLDto response = new RemoveGameParticipantResponseGraphQLDto();
        response.setId(id);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public RemoveGameParticipantsResponseGraphQLDto removeGameParticipants(
            @Argument RemoveGameParticipantsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        List<Long> ids = new ArrayList<>();

        if (input.individuals() != null) {
            for (Long playerId : input.individuals().playerIds()) {
                Optional<IndividualParticipant> deleted = gameParticipantService.deleteIndividualParticipant(
                        input.individuals().gameId(), playerId, principal);
                deleted.ifPresent(individualParticipant -> ids.add(individualParticipant.getId()));
            }
        } else {
            List<TeamInstance> deleted = gameParticipantService.deleteTeamInstances(
                    input.teamInstances().ids(), principal);
            ids.addAll(deleted.stream().map(TeamInstance::getId).toList());
        }
        RemoveGameParticipantsResponseGraphQLDto response = new RemoveGameParticipantsResponseGraphQLDto();
        response.setIds(ids);
        return response;
    }

    @BatchMapping(typeName = "IndividualParticipant")
    public Map<IndividualParticipantGraphQLDto, PlayerGraphQLDto> player(
            List<IndividualParticipantGraphQLDto> individualParticipants,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> playerIds = individualParticipants.stream()
                .map(IndividualParticipantGraphQLDto::getPlayerId)
                .collect(Collectors.toSet());
        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<Long, IndividualParticipantGraphQLDto> individualParticipantByPlayerId = individualParticipants.stream()
                .collect(Collectors.toMap(IndividualParticipantGraphQLDto::getPlayerId, Function.identity()));
        Map<IndividualParticipantGraphQLDto, PlayerGraphQLDto> response = new HashMap<>();

        boolean hasNext;
        do {
            Window<Player> window = playerService.getPlayers(playerIds, new Scrollable(position, limit, sort));
            for (Player player : window) {
                PlayerGraphQLDto playerGraphQLDto = conversionService.convert(player, PlayerGraphQLDto.class);
                response.put(individualParticipantByPlayerId.get(player.getId()), playerGraphQLDto);
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }

    @BatchMapping(typeName = "TeamInstance")
    public Map<TeamInstanceGraphQLDto, List<PlayerGraphQLDto>> players(
            List<TeamInstanceGraphQLDto> teamInstances, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> teamInstanceIds =
                teamInstances.stream().map(TeamInstanceGraphQLDto::getId).collect(Collectors.toSet());

        Map<Long, List<Player>> playersByTeamInstanceId =
                gameParticipantService.getPlayersInTeamInstances(teamInstanceIds);

        // Map DTOs back to converted results
        return teamInstances.stream()
                .collect(Collectors.toMap(
                        teamInstance -> teamInstance,
                        teamInstance ->
                                playersByTeamInstanceId
                                        .getOrDefault(teamInstance.getId(), Collections.emptyList())
                                        .stream()
                                        .map(player -> conversionService.convert(player, PlayerGraphQLDto.class))
                                        .toList()));
    }
}
