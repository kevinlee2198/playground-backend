package com.wilton.playground.core.controller;

import com.wilton.playground.core.controller.dto.CreateTeamInstancesInputGraphQLDto;
import com.wilton.playground.core.controller.dto.CreateTeamInstancesResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteTeamInstancesInputGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteTeamInstancesResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto; // Import the DTO
import com.wilton.playground.core.controller.dto.UpdateTeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateTeamInstancesInputGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.TeamInstanceService;
import com.wilton.playground.core.service.dto.CreateTeamInstancesRequest;
import com.wilton.playground.core.service.dto.UpdateInstanceSaveRequest;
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
public class TeamInstanceController {
    private static final Logger log = LoggerFactory.getLogger(TeamInstanceController.class);

    private final TeamInstanceService teamInstanceService;
    private final ConversionService conversionService;

    @Autowired
    public TeamInstanceController(TeamInstanceService teamInstanceService, ConversionService conversionService) {
        this.teamInstanceService = teamInstanceService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public CreateTeamInstancesResponseGraphQLDto createTeamInstances(
            @Argument CreateTeamInstancesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        List<CreateTeamInstancesRequest> requests = input.teamInstances().stream()
                .map(dto -> conversionService.convert(dto, CreateTeamInstancesRequest.class))
                .peek(request -> request.setGameId(input.gameId()))
                .toList();
        List<TeamInstanceGraphQLDto> savedTeamInstances =
                teamInstanceService.createTeamInstances(requests, playgroundPrincipal).stream()
                        .map(savedTeamInstance ->
                                conversionService.convert(savedTeamInstance, TeamInstanceGraphQLDto.class))
                        .toList();
        CreateTeamInstancesResponseGraphQLDto response = new CreateTeamInstancesResponseGraphQLDto();
        response.setTeamInstances(savedTeamInstances);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UpdateTeamInstanceGraphQLDto updateTeamInstances(
            @Argument UpdateTeamInstancesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        List<UpdateInstanceSaveRequest> requests = input.teamInstances().stream()
                .map(dto -> conversionService.convert(dto, UpdateInstanceSaveRequest.class))
                .toList();
        List<TeamInstanceGraphQLDto> savedTeamInstances =
                teamInstanceService.updateTeamInstances(requests, playgroundPrincipal).stream()
                        .map(savedTeamInstance ->
                                conversionService.convert(savedTeamInstance, TeamInstanceGraphQLDto.class))
                        .toList();
        UpdateTeamInstanceGraphQLDto response = new UpdateTeamInstanceGraphQLDto();
        response.setTeamInstances(savedTeamInstances);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public DeleteTeamInstancesResponseGraphQLDto deleteTeamInstances(
            @Argument DeleteTeamInstancesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        List<TeamInstanceGraphQLDto> deletedTeamInstances =
                teamInstanceService.deleteTeamInstances(input.ids(), playgroundPrincipal).stream()
                        .map(savedTeamInstance ->
                                conversionService.convert(savedTeamInstance, TeamInstanceGraphQLDto.class))
                        .toList();
        DeleteTeamInstancesResponseGraphQLDto response = new DeleteTeamInstancesResponseGraphQLDto();
        response.setTeamInstances(deletedTeamInstances);
        return response;
    }

    @BatchMapping(typeName = "TeamInstance")
    public Map<TeamInstanceGraphQLDto, List<PlayerGraphQLDto>> players(
            List<TeamInstanceGraphQLDto> teamInstances, @ContextValue PlaygroundPrincipal playgroundPrincipal) {
        // Extract IDs from the DTOs
        Set<Long> teamInstanceIds =
                teamInstances.stream().map(TeamInstanceGraphQLDto::getId).collect(Collectors.toSet());

        // Service call still returns Domain Objects (Player)
        Map<Long, List<Player>> playersByTeamInstanceId =
                teamInstanceService.getPlayersInTeamInstances(teamInstanceIds);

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
