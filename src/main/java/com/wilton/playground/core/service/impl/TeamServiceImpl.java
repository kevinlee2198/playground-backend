package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.Team;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.repository.TeamRepository;
import com.wilton.playground.core.service.TeamService;
import com.wilton.playground.core.service.dto.TeamSaveRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;

@Service
public class TeamServiceImpl implements TeamService {
    private static final Logger log = LoggerFactory.getLogger(TeamServiceImpl.class);

    private static final String TEAM_RESOURCE_NAME = "team";

    private final TeamRepository teamRepository;
    private final GameRepository gameRepository;
    private final PlayerRepository playerRepository;
    private final PermissionService permissionService;

    @Autowired
    public TeamServiceImpl(
            TeamRepository teamRepository,
            GameRepository gameRepository,
            PlayerRepository playerRepository,
            PermissionService permissionService) {
        this.teamRepository = teamRepository;
        this.gameRepository = gameRepository;
        this.playerRepository = playerRepository;
        this.permissionService = permissionService;
    }

    @Override
    public Optional<Team> getTeam(Long id) {
        return teamRepository.findById(id);
    }

    @Override
    public Team getTeamStrict(Long id) throws ResourceNotFoundException {
        return teamRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_RESOURCE_NAME, "id", id));
    }

    @Override
    public List<Team> saveTeams(List<TeamSaveRequest> teamSaveRequests, PlaygroundUser principal) {
        List<Team> teamsToSave = teamSaveRequests.stream()
                .map(teamSaveRequest -> teamSaveRequest.getId() == null
                        ? createTeam(teamSaveRequest, principal)
                        : updateTeam(teamSaveRequest, principal))
                .toList();

        return teamRepository.saveAll(teamsToSave);
    }

    private Team createTeam(TeamSaveRequest teamSaveRequest, PlaygroundUser principal) {
        canUserPerformActionStrict(
                permissionService, principal, TEAM_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        Team team = new Team();
        addTeamSaveRequestInfoToTeam(team, teamSaveRequest);
        return team;
    }

    private Team updateTeam(TeamSaveRequest teamSaveRequest, PlaygroundUser principal) {
        Team team = getTeamStrict(teamSaveRequest.getId());
        canUserPerformActionStrict(
                permissionService, principal, TEAM_RESOURCE_NAME, team, PlaygroundResourceAction.CREATE);

        addTeamSaveRequestInfoToTeam(team, teamSaveRequest);
        return team;
    }

    private void addTeamSaveRequestInfoToTeam(Team team, TeamSaveRequest teamSaveRequest) {
        team.setName(teamSaveRequest.getName());
        team.setDescription(teamSaveRequest.getDescription());
        team.setGame(gameRepository.getReferenceById(teamSaveRequest.getGameId()));
        team.setPlayers(teamSaveRequest.getPlayerIds().stream()
                .map(playerRepository::getReferenceById)
                .collect(Collectors.toSet()));
        team.setAttributes(teamSaveRequest.getAttributes());
    }

    @Override
    public Window<Team> getTeamsByGameId(Long gameId, Scrollable scrollable) {
        return teamRepository.findByGameId(gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    public Map<Long, List<Player>> getPlayersInTeams(Set<Long> teamIds) {
        return teamRepository.findAllByIdIn(teamIds).stream()
                .collect(Collectors.toMap(Team::getId, team -> new ArrayList<>(team.getPlayers())));
    }
}
