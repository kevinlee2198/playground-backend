package com.wilton.playground.game.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.domain.TeamInstance;
import com.wilton.playground.game.repository.GameRepository;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.repository.TeamRepository;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import com.wilton.playground.game.service.dto.TeamInstanceSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class GameServiceImpl implements GameService {
    private final GameRepository gameRepository;
    private final PlayerRepository playerRepository;
    private final TeamRepository teamRepository;

    @Autowired
    public GameServiceImpl(GameRepository gameRepository, PlayerRepository playerRepository, TeamRepository teamRepository) {
        this.gameRepository = gameRepository;
        this.playerRepository = playerRepository;
        this.teamRepository = teamRepository;
    }

    @Override
    public Optional<Game> getGame(Long id) {
        return gameRepository.findEagerById(id);
    }

    @Override
    public List<Game> getGames(Set<Long> ids) {
        return gameRepository.findAllEagerByIdIn(ids);
    }

    @Override
    @Transactional
    public Game saveGame(GameSaveRequest gameSaveRequest) {
        Game gameToSave;
        if (gameSaveRequest.getId() == null) {
            gameToSave = new Game(gameSaveRequest);
        } else {
            gameToSave = getGame(gameSaveRequest.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameSaveRequest.getId()));
            gameToSave.addGameSaveRequestData(gameSaveRequest);
        }

        Set<Long> teamInstanceIdsThatHaveBeenUpdated = upsertTeamInstanceEntities(gameToSave, gameSaveRequest);
        removeTeamInstances(gameToSave, teamInstanceIdsThatHaveBeenUpdated);
        return gameRepository.save(gameToSave);
    }

    private Set<Long> upsertTeamInstanceEntities(Game gameToSave, GameSaveRequest gameSaveRequest) {
        Map<Long, TeamInstance> idToTeamInstance = gameToSave.getTeamInstances()
                .stream()
                .collect(Collectors.toMap(
                        TeamInstance::getId,
                        teamInstance -> teamInstance
                ));
        Set<Long> teamInstanceIdsThatHaveBeenUpdated = new HashSet<>();
        for (TeamInstanceSaveRequest saveRequest : gameSaveRequest.getTeamInstanceSaveRequests()) {
            if (saveRequest.getId() == null) {
                TeamInstance teamInstance = new TeamInstance();
                addSaveRequestData(teamInstance, saveRequest, gameToSave);
                gameToSave.getTeamInstances().add(teamInstance);
                continue;
            }
            TeamInstance teamInstance = idToTeamInstance.get(saveRequest.getId());
            if (teamInstance != null) {
                addSaveRequestData(teamInstance, saveRequest, gameToSave);
                gameToSave.getTeamInstances().add(teamInstance);
                teamInstanceIdsThatHaveBeenUpdated.add(teamInstance.getId());
            } else {
                throw new ResourceNotFoundException("team instance", "id", saveRequest.getId());
            }
        }
        return teamInstanceIdsThatHaveBeenUpdated;
    }

    private void addSaveRequestData(TeamInstance teamInstance, TeamInstanceSaveRequest saveRequest, Game game) {
        teamInstance.setName(saveRequest.getName());
        teamInstance.setDescription(saveRequest.getDescription());
        teamInstance.setAttributes(saveRequest.getAttributes());
        teamInstance.setPlayers(saveRequest.getPlayerIds()
                .stream()
                .map(playerRepository::getReferenceById)
                .collect(Collectors.toSet()));

        if (saveRequest.getTeamId() != null) {
            teamInstance.setTeam(teamRepository.getReferenceById(saveRequest.getTeamId()));
        }
        teamInstance.setGame(game);
    }

    private void removeTeamInstances(Game gameToSave, Set<Long> teamInstanceIdsThatHaveBeenUpdated) {
        Set<TeamInstance> teamInstancesToRemove = gameToSave.getTeamInstances()
                .stream()
                .filter(teamInstance -> teamInstance.getId() != null)
                .filter(teamInstance ->  !teamInstanceIdsThatHaveBeenUpdated.contains(teamInstance.getId()))
                .collect(Collectors.toSet());

        gameToSave.getTeamInstances().removeAll(teamInstancesToRemove);
    }

    @Override
    public void deleteGame(Long id) {
        gameRepository.deleteById(id);
    }
}
