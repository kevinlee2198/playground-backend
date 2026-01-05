package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.security.SecurityUtil.filterEntities;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;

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
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.collections4.MapUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    public boolean isPlayerInGame(Long playerId, Long gameId) {
        return teamInstanceRepository.existsByGame_IdAndPlayers_Id(gameId, playerId);
    }

    @Override
    public Map<Long, Boolean> arePlayersInGame(Set<Long> playerIds, Long gameId) {
        Set<Long> presentPlayerIds = teamInstanceRepository.findPlayerIdsInGame(gameId, playerIds);

        return playerIds.stream().collect(Collectors.toMap(Function.identity(), presentPlayerIds::contains));
    }

    @Override
    @Transactional
    public TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, TEAM_INSTANCE_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        TeamInstance teamInstanceToSave = createTeamInstance(request);
        return teamInstanceRepository.save(teamInstanceToSave);
    }

    @Override
    @Transactional
    public List<TeamInstance> createTeamInstances(
            List<CreateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, TEAM_INSTANCE_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        List<TeamInstance> teamInstancesToSave =
                requests.stream().map(this::createTeamInstance).toList();
        return teamInstanceRepository.saveAll(teamInstancesToSave);
    }

    @Override
    public TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal) {
        TeamInstance teamInstance = getTeamInstanceStrict(request.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstance,
                PlaygroundResourceAction.UPDATE);
        updateTeamInstance(request, teamInstance);
        return teamInstanceRepository.save(teamInstance);
    }

    @Override
    @Transactional
    public List<TeamInstance> updateTeamInstances(
            List<UpdateTeamInstanceRequest> requests, PlaygroundPrincipal principal) {
        Set<Long> ids = requests.stream().map(UpdateTeamInstanceRequest::getId).collect(Collectors.toSet());
        List<TeamInstance> teamInstances = teamInstanceRepository.findAllById(ids);
        teamInstances = filterEntities(
                permissionService,
                principal,
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstances,
                PlaygroundResourceAction.UPDATE);

        Map<Long, TeamInstance> teamInstanceMap =
                teamInstances.stream().collect(Collectors.toMap(TeamInstance::getId, Function.identity()));

        for (UpdateTeamInstanceRequest request : requests) {
            TeamInstance teamInstance = teamInstanceMap.get(request.getId());
            if (teamInstance != null) {
                updateTeamInstance(request, teamInstance);
            }
        }

        return teamInstanceRepository.saveAll(teamInstanceMap.values());
    }

    private TeamInstance createTeamInstance(CreateTeamInstanceRequest request) {
        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setName(request.getName());
        teamInstance.setDescription(request.getDescription());
        teamInstance.setPlayers(request.getPlayerIds().stream()
                .map(playerRepository::getReferenceById)
                .collect(Collectors.toSet()));
        teamInstance.setGame(gameRepository.getReferenceById(request.getGameId()));
        teamInstance.setAttributes(MapUtils.emptyIfNull(request.getAttributes()));
        return teamInstance;
    }

    private void updateTeamInstance(UpdateTeamInstanceRequest request, TeamInstance teamInstance) {
        request.getName().ifPresent(teamInstance::setName);
        callIfNotOmitted(request.getDescription(), teamInstance::setDescription);
        callIfNotOmitted(
                request.getPlayerIds(),
                playerIds -> teamInstance.setPlayers(playerIds.stream()
                        .map(playerRepository::getReferenceById)
                        .collect(Collectors.toSet())),
                Set.of());
        callIfNotOmitted(
                request.getAttributes(),
                attributes -> teamInstance.setAttributes(MapUtils.emptyIfNull(attributes)),
                Map.of());
    }

    @Override
    public Optional<TeamInstance> deleteTeamInstance(Long id, PlaygroundPrincipal principal) {
        Optional<TeamInstance> teamInstance = getTeamInstance(id);
        teamInstance.ifPresent(foundTeamInstance -> {
            canUserPerformActionStrict(
                    permissionService,
                    principal,
                    TEAM_INSTANCE_RESOURCE_NAME,
                    foundTeamInstance,
                    PlaygroundResourceAction.DELETE);
            teamInstanceRepository.deleteById(id);
        });
        return teamInstance;
    }

    @Override
    @Transactional
    public List<TeamInstance> deleteTeamInstances(Set<Long> ids, PlaygroundPrincipal principal) {
        List<TeamInstance> teamInstances = teamInstanceRepository.findAllById(ids);
        teamInstances = filterEntities(
                permissionService,
                principal,
                TEAM_INSTANCE_RESOURCE_NAME,
                teamInstances,
                PlaygroundResourceAction.DELETE);
        teamInstanceRepository.deleteAllById(
                teamInstances.stream().map(TeamInstance::getId).collect(Collectors.toSet()));
        return teamInstances;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<TeamInstance> getTeamInstancesByGameId(Long gameId, Scrollable scrollable) {
        return teamInstanceRepository.findByGame_Id(
                gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Player>> getPlayersInTeamInstances(Set<Long> teamInstanceIds) {
        return teamInstanceRepository.findAllByIdIn(teamInstanceIds).stream()
                .collect(Collectors.toMap(
                        TeamInstance::getId, teamInstance -> new ArrayList<>(teamInstance.getPlayers())));
    }
}
