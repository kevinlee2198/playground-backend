package com.wilton.playground.core.controller;

import com.wilton.playground.core.controller.dto.CreateIndividualParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.CreateIndividualParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.CreateTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.CreateTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.CreateTeamInstancesInputGraphQLDto;
import com.wilton.playground.core.controller.dto.CreateTeamInstancesResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteIndividualParticipantInputGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteIndividualParticipantResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteTeamInstancesInputGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteTeamInstancesResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto; // Import the DTO
import com.wilton.playground.core.controller.dto.UpdateTeamInstanceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateTeamInstanceResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateTeamInstancesInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateTeamInstancesResponseGraphQLDto;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
public class GameParticipantController {
    private static final Logger log = LoggerFactory.getLogger(GameParticipantController.class);

    private final GameParticipantService gameParticipantService;
    private final ConversionService conversionService;

    @Autowired
    public GameParticipantController(
            GameParticipantService gameParticipantService, ConversionService conversionService) {
        this.gameParticipantService = gameParticipantService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public CreateIndividualParticipantResponseGraphQLDto createIndividualParticipant(
            @Argument CreateIndividualParticipantInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        CreateIndividualParticipantRequest request =
                conversionService.convert(input, CreateIndividualParticipantRequest.class);
        IndividualParticipant individualParticipant =
                gameParticipantService.createIndividualParticipant(request, principal);
        CreateIndividualParticipantResponseGraphQLDto response = new CreateIndividualParticipantResponseGraphQLDto();
        response.setIndividualParticipant(
                conversionService.convert(individualParticipant, IndividualParticipantGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public CreateTeamInstanceResponseGraphQLDto createTeamInstance(
            @Argument CreateTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        CreateTeamInstanceRequest request = conversionService.convert(input, CreateTeamInstanceRequest.class);
        TeamInstanceGraphQLDto savedTeamInstance = conversionService.convert(
                gameParticipantService.createTeamInstance(request, playgroundPrincipal), TeamInstanceGraphQLDto.class);
        CreateTeamInstanceResponseGraphQLDto response = new CreateTeamInstanceResponseGraphQLDto();
        response.setTeamInstance(savedTeamInstance);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public CreateTeamInstancesResponseGraphQLDto createTeamInstances(
            @Argument CreateTeamInstancesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        List<CreateTeamInstanceRequest> requests = input.teamInstances().stream()
                .map(dto -> conversionService.convert(dto, CreateTeamInstanceRequest.class))
                .toList();
        List<TeamInstanceGraphQLDto> savedTeamInstances =
                gameParticipantService.createTeamInstances(requests, playgroundPrincipal).stream()
                        .map(savedTeamInstance ->
                                conversionService.convert(savedTeamInstance, TeamInstanceGraphQLDto.class))
                        .toList();
        CreateTeamInstancesResponseGraphQLDto response = new CreateTeamInstancesResponseGraphQLDto();
        response.setTeamInstances(savedTeamInstances);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UpdateTeamInstanceResponseGraphQLDto updateTeamInstance(
            @Argument UpdateTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        UpdateTeamInstanceRequest request = conversionService.convert(input, UpdateTeamInstanceRequest.class);
        TeamInstanceGraphQLDto savedTeamInstance = conversionService.convert(
                gameParticipantService.updateTeamInstance(request, playgroundPrincipal), TeamInstanceGraphQLDto.class);
        UpdateTeamInstanceResponseGraphQLDto response = new UpdateTeamInstanceResponseGraphQLDto();
        response.setTeamInstance(savedTeamInstance);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UpdateTeamInstancesResponseGraphQLDto updateTeamInstances(
            @Argument UpdateTeamInstancesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        List<UpdateTeamInstanceRequest> requests = input.teamInstances().stream()
                .map(dto -> conversionService.convert(dto, UpdateTeamInstanceRequest.class))
                .toList();
        List<TeamInstanceGraphQLDto> savedTeamInstances =
                gameParticipantService.updateTeamInstances(requests, playgroundPrincipal).stream()
                        .map(savedTeamInstance ->
                                conversionService.convert(savedTeamInstance, TeamInstanceGraphQLDto.class))
                        .toList();
        UpdateTeamInstancesResponseGraphQLDto response = new UpdateTeamInstancesResponseGraphQLDto();
        response.setTeamInstances(savedTeamInstances);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public DeleteIndividualParticipantResponseGraphQLDto deleteIndividualParticipant(
            @Argument DeleteIndividualParticipantInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        gameParticipantService.deleteIndividualParticipant(input.gameId(), input.playerId(), playgroundPrincipal);
        DeleteIndividualParticipantResponseGraphQLDto response = new DeleteIndividualParticipantResponseGraphQLDto();
        response.setPlayerId(input.playerId());
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public DeleteTeamInstanceResponseGraphQLDto deleteTeamInstance(
            @Argument DeleteTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        gameParticipantService.deleteTeamInstance(input.id(), playgroundPrincipal);
        DeleteTeamInstanceResponseGraphQLDto response = new DeleteTeamInstanceResponseGraphQLDto();
        response.setId(input.id());
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public DeleteTeamInstancesResponseGraphQLDto deleteTeamInstances(
            @Argument DeleteTeamInstancesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        List<Long> deletedTeamInstanceIds =
                gameParticipantService.deleteTeamInstances(input.ids(), playgroundPrincipal);
        DeleteTeamInstancesResponseGraphQLDto response = new DeleteTeamInstancesResponseGraphQLDto();
        response.setIds(deletedTeamInstanceIds);
        return response;
    }

    @BatchMapping(typeName = "TeamInstance")
    public Map<TeamInstanceGraphQLDto, List<PlayerGraphQLDto>> players(
            List<TeamInstanceGraphQLDto> teamInstances, @ContextValue PlaygroundPrincipal principal) {
        // Extract IDs from the DTOs
        Set<Long> teamInstanceIds =
                teamInstances.stream().map(TeamInstanceGraphQLDto::getId).collect(Collectors.toSet());

        // Service call still returns Domain Objects (Player)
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
