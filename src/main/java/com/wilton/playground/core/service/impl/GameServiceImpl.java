package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformAction;
import static com.wilton.playground.common.security.SecurityUtil.filterEntities;
import static java.util.stream.Collectors.toSet;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Team;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.GameSaveRequest;
import com.wilton.playground.core.service.dto.TeamSaveRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
public class GameServiceImpl implements GameService {
    private static final String GAME_RESOURCE_NAME = "game";

    private final GameRepository gameRepository;
    private final PlayerRepository playerRepository;
    private final PermissionService permissionService;

    @Autowired
    public GameServiceImpl(
            GameRepository gameRepository, PlayerRepository playerRepository, PermissionService permissionService) {
        this.gameRepository = gameRepository;
        this.playerRepository = playerRepository;
        this.permissionService = permissionService;
    }

    @Override
    public Optional<Game> getGame(Long id, PlaygroundUser principal) {
        Optional<Game> game = gameRepository.findById(id);
        game.ifPresent(value -> {
            if (!canUserPerformAction(
                    permissionService, principal, GAME_RESOURCE_NAME, value, PlaygroundResourceAction.READ)) {
                throw new AccessDeniedException("User cannot read " + GAME_RESOURCE_NAME);
            }
        });
        return game;
    }

    @Override
    public Game getGameStrict(Long id, PlaygroundUser principal) throws ResourceNotFoundException {
        return getGame(id, principal).orElseThrow(() -> new ResourceNotFoundException("post", "id", id));
    }

    @Override
    public List<Game> getGames(Set<Long> ids, PlaygroundUser principal) {
        List<Game> games = gameRepository.findAllById(ids);

        return filterEntities(permissionService, principal, GAME_RESOURCE_NAME, games, PlaygroundResourceAction.READ);
    }

    @Override
    public Game saveGame(GameSaveRequest gameSaveRequest, PlaygroundUser principal) {
        Game gameToSave;
        if (gameSaveRequest.getId() == null) {
            return createGame(gameSaveRequest, principal);
        } else {
            gameToSave = gameRepository
                    .findById(gameSaveRequest.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameSaveRequest.getId()));
            addGameSaveRequestData(gameToSave, gameSaveRequest);
        }

        Set<Long> teamInstanceIdsThatHaveBeenUpdated = upsertTeamInstanceEntities(gameToSave, gameSaveRequest);
        removeTeamInstances(gameToSave, teamInstanceIdsThatHaveBeenUpdated);
        return gameRepository.save(gameToSave);
    }

    private Game createGame(GameSaveRequest gameSaveRequest, PlaygroundUser principal) {
        canUserPerformAction(permissionService, principal, GAME_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        Game gameToSave = new Game();
        addGameSaveRequestData(gameToSave, gameSaveRequest);
        upsertTeamInstanceEntities(gameToSave, gameSaveRequest);
        return gameRepository.save(gameToSave);
    }

    private void addGameSaveRequestData(Game game, GameSaveRequest gameSaveRequest) {
        game.setId(gameSaveRequest.getId());
        game.setStartDate(gameSaveRequest.getStartDate());
        game.setEndDate(gameSaveRequest.getEndDate());
        game.setSportType(gameSaveRequest.getSportType());
    }

    private Set<Long> upsertTeamInstanceEntities(Game gameToSave, GameSaveRequest gameSaveRequest) {
        Map<Long, Team> idToTeam = CollectionUtils.emptyIfNull(gameToSave.getTeams()).stream()
                .collect(Collectors.toMap(Team::getId, Function.identity()));
        Set<Long> teamIdsThatHaveBeenUpdated = new HashSet<>();
        for (TeamSaveRequest saveRequest : gameSaveRequest.getTeamSaveRequests()) {
            if (saveRequest.getId() == null) {
                Team team = new Team();
                addSaveRequestData(team, saveRequest, gameToSave);
                gameToSave.getTeams().add(team);
                continue;
            }
            Team team = idToTeam.get(saveRequest.getId());
            if (team != null) {
                addSaveRequestData(team, saveRequest, gameToSave);
                gameToSave.getTeams().add(team);
                teamIdsThatHaveBeenUpdated.add(team.getId());
            } else {
                throw new ResourceNotFoundException("team", "id", saveRequest.getId());
            }
        }
        return teamIdsThatHaveBeenUpdated;
    }

    private void addSaveRequestData(Team team, TeamSaveRequest saveRequest, Game game) {
        team.setName(saveRequest.getName());
        team.setDescription(saveRequest.getDescription());
        team.setAttributes(saveRequest.getAttributes());
        team.setPlayers(saveRequest.getPlayerIds().stream()
                .map(playerRepository::getReferenceById)
                .collect(toSet()));
        team.setGame(game);
    }

    private void removeTeamInstances(Game gameToSave, Set<Long> teamIdsThatHaveBeenUpdated) {
        Set<Team> teamsToRemove = gameToSave.getTeams().stream()
                .filter(team -> team.getId() != null)
                .filter(team -> !teamIdsThatHaveBeenUpdated.contains(team.getId()))
                .collect(toSet());

        gameToSave.getTeams().removeAll(teamsToRemove);
    }

    @Override
    public void deleteGame(Long id, PlaygroundUser principal) {
        Optional<Game> game = gameRepository.findById(id);
        if (game.isEmpty()) {
            return;
        }
        canUserPerformAction(
                permissionService, principal, GAME_RESOURCE_NAME, game.get(), PlaygroundResourceAction.DELETE);
        gameRepository.deleteById(id);
    }
}
