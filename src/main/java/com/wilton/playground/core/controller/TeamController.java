package com.wilton.playground.core.controller;

import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.SaveTeamGraphQLDto;
import com.wilton.playground.core.controller.dto.SaveTeamsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamGraphQLDto; // Import the DTO
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.TeamService;
import com.wilton.playground.core.service.dto.TeamSaveRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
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
public class TeamController {
    private static final Logger log = LoggerFactory.getLogger(TeamController.class);

    private final TeamService teamService;
    private final ConversionService conversionService;

    @Autowired
    public TeamController(TeamService teamService, ConversionService conversionService) {
        this.teamService = teamService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public SaveTeamGraphQLDto saveTeams(
            @Argument SaveTeamsInputGraphQLDto input, @AuthenticationPrincipal PlaygroundUser playgroundUser) {
        List<TeamSaveRequest> teamSaveRequests = input.teams().stream()
                .map(dto -> conversionService.convert(dto, TeamSaveRequest.class))
                .peek(request -> request.setGameId(input.gameId()))
                .toList();
        List<TeamGraphQLDto> savedTeams = teamService.saveTeams(teamSaveRequests, playgroundUser).stream()
                .map(savedTeam -> conversionService.convert(savedTeam, TeamGraphQLDto.class))
                .toList();
        SaveTeamGraphQLDto returnObject = new SaveTeamGraphQLDto();
        returnObject.setGameId(input.gameId());
        returnObject.setTeams(savedTeams);
        return returnObject;
    }

    @BatchMapping(typeName = "Team")
    public Map<TeamGraphQLDto, List<PlayerGraphQLDto>> players(List<TeamGraphQLDto> teams) {
        // Extract IDs from the DTOs
        Set<Long> teamIds = teams.stream()
                .map(TeamGraphQLDto::getId) // Assuming DTO has getId() or id()
                .collect(Collectors.toSet());

        // Service call still returns Domain Objects (Player)
        Map<Long, List<Player>> playersByTeamId = teamService.getPlayersInTeams(teamIds);

        // Map DTOs back to converted results
        return teams.stream()
                .collect(Collectors.toMap(
                        team -> team,
                        team -> playersByTeamId.getOrDefault(team.getId(), Collections.emptyList()).stream()
                                .map(player -> conversionService.convert(player, PlayerGraphQLDto.class))
                                .toList()));
    }
}
