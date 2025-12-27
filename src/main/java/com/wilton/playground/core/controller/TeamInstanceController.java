package com.wilton.playground.core.controller;

import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.SaveTeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.SaveTeamInstancesInputGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstancesGraphQLDto; // Import the DTO
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.TeamInstanceService;
import com.wilton.playground.core.service.dto.TeamInstanceSaveRequest;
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
    public SaveTeamInstanceGraphQLDto saveTeamInstances(
            @Argument SaveTeamInstancesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        List<TeamInstanceSaveRequest> teamInstanceSaveRequests = input.teamInstances().stream()
                .map(dto -> conversionService.convert(dto, TeamInstanceSaveRequest.class))
                .peek(request -> request.setGameId(input.gameId()))
                .toList();
        List<TeamInstancesGraphQLDto> savedTeamInstances =
                teamInstanceService.saveTeamInstances(teamInstanceSaveRequests, playgroundPrincipal).stream()
                        .map(savedTeamInstance ->
                                conversionService.convert(savedTeamInstance, TeamInstancesGraphQLDto.class))
                        .toList();
        SaveTeamInstanceGraphQLDto returnObject = new SaveTeamInstanceGraphQLDto();
        returnObject.setGameId(input.gameId());
        returnObject.setTeamInstances(savedTeamInstances);
        return returnObject;
    }

    @BatchMapping(typeName = "TeamInstance")
    public Map<TeamInstancesGraphQLDto, List<PlayerGraphQLDto>> players(
            List<TeamInstancesGraphQLDto> teamInstances,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        // Extract IDs from the DTOs
        Set<Long> teamInstanceIds =
                teamInstances.stream().map(TeamInstancesGraphQLDto::getId).collect(Collectors.toSet());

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
