package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.TeamInstanceService;
import com.wilton.playground.core.service.dto.TeamInstanceSaveRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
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
public class TeamInstanceServiceImpl implements TeamInstanceService {
    private static final Logger log = LoggerFactory.getLogger(TeamInstanceServiceImpl.class);

    private static final String TEAM_INSTANCE_RESOURCE_NAME = "team-instance";

    private final TeamInstanceRepository teamInstanceRepository;
    private final GameRepository gameRepository;
    private final PlayerRepository playerRepository;
    private final PermissionService permissionService;

    @Autowired
    public TeamInstanceServiceImpl(
            TeamInstanceRepository teamInstanceRepository,
            GameRepository gameRepository,
            PlayerRepository playerRepository,
            PermissionService permissionService) {
        this.teamInstanceRepository = teamInstanceRepository;
        this.gameRepository = gameRepository;
        this.playerRepository = playerRepository;
        this.permissionService = permissionService;
    }

    @Override
    public Optional<TeamInstance> getTeamInstance(Long id) {
        return teamInstanceRepository.findById(id);
    }

    @Override
    public TeamInstance getTeamInstanceStrict(Long id) throws ResourceNotFoundException {
        return teamInstanceRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", id));
    }

    @Override
    public List<TeamInstance> saveTeamInstances(
            List<TeamInstanceSaveRequest> teamInstanceSaveRequests, PlaygroundPrincipal principal) {
        List<TeamInstance> teamInstancesToSave = teamInstanceSaveRequests.stream()
                .map(teamInstanceSaveRequest -> teamInstanceSaveRequest.getId() == null
                        ? createTeamInstance(teamInstanceSaveRequest, principal)
                        : updateTeamInstance(teamInstanceSaveRequest, principal))
                .toList();

        return teamInstanceRepository.saveAll(teamInstancesToSave);
    }

    private TeamInstance createTeamInstance(
            TeamInstanceSaveRequest teamInstanceSaveRequest, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, TEAM_INSTANCE_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        TeamInstance teamInstance = new TeamInstance();
        addTeamSaveRequestInfoToTeamInstance(teamInstance, teamInstanceSaveRequest);
        return teamInstance;
    }

    private TeamInstance updateTeamInstance(
            TeamInstanceSaveRequest teamInstanceSaveRequest, PlaygroundPrincipal principal) {
        TeamInstance teamInstance = getTeamInstanceStrict(teamInstanceSaveRequest.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstance,
                PlaygroundResourceAction.CREATE);

        addTeamSaveRequestInfoToTeamInstance(teamInstance, teamInstanceSaveRequest);
        return teamInstance;
    }

    private void addTeamSaveRequestInfoToTeamInstance(
            TeamInstance teamInstance, TeamInstanceSaveRequest teamInstanceSaveRequest) {
        teamInstance.setName(teamInstanceSaveRequest.getName());
        teamInstance.setDescription(teamInstanceSaveRequest.getDescription());
        teamInstance.setGame(gameRepository.getReferenceById(teamInstanceSaveRequest.getGameId()));
        teamInstance.setPlayers(teamInstanceSaveRequest.getPlayerIds().stream()
                .map(playerRepository::getReferenceById)
                .collect(Collectors.toSet()));
        teamInstance.setAttributes(teamInstanceSaveRequest.getAttributes());
    }

    @Override
    public Window<TeamInstance> getTeamInstancesByGameId(Long gameId, Scrollable scrollable) {
        return teamInstanceRepository.findByGameId(
                gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    public Map<Long, List<Player>> getPlayersInTeamInstances(Set<Long> teamInstanceIds) {
        return teamInstanceRepository.findAllByIdIn(teamInstanceIds).stream()
                .collect(Collectors.toMap(
                        TeamInstance::getId, teamInstance -> new ArrayList<>(teamInstance.getPlayers())));
    }
}
