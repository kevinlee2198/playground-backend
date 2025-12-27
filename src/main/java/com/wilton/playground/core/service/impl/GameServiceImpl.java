package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.security.SecurityUtil.filterEntities;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.GameSaveRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class GameServiceImpl implements GameService {
    private static final String GAME_RESOURCE_NAME = "game";

    private final GameRepository gameRepository;
    private final PermissionService permissionService;

    @Autowired
    public GameServiceImpl(GameRepository gameRepository, PermissionService permissionService) {
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
    }

    @Override
    public Optional<Game> getGame(Long id, PlaygroundUser principal) {
        Optional<Game> game = gameRepository.findById(id);
        game.ifPresent(value -> canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, value, PlaygroundResourceAction.READ));
        return game;
    }

    @Override
    public Optional<Game> getGame(Long id) {
        return gameRepository.findById(id);
    }

    @Override
    public Game getGameStrict(Long id, PlaygroundUser principal) throws ResourceNotFoundException {
        return getGame(id, principal).orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
    }

    @Override
    public Game getGameStrict(Long id) throws ResourceNotFoundException {
        return getGame(id).orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
    }

    @Override
    public List<Game> getGames(Set<Long> ids) {
        return gameRepository.findAllById(ids);
    }

    @Override
    public List<Game> getGames(Set<Long> ids, PlaygroundUser principal) {
        List<Game> games = getGames(ids);

        return filterEntities(permissionService, principal, GAME_RESOURCE_NAME, games, PlaygroundResourceAction.READ);
    }

    @Override
    public Game saveGame(GameSaveRequest gameSaveRequest, PlaygroundUser principal) {
        return gameSaveRequest.getId() == null
                ? createGame(gameSaveRequest, principal)
                : updateGame(gameSaveRequest, principal);
    }

    private Game createGame(GameSaveRequest gameSaveRequest, PlaygroundUser principal) {
        canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        Game gameToSave = new Game();
        gameToSave.setStartDate(gameSaveRequest.getStartDate());
        gameToSave.setEndDate(gameSaveRequest.getEndDate());
        gameToSave.setSportType(gameSaveRequest.getSportType());
        return gameRepository.save(gameToSave);
    }

    private Game updateGame(GameSaveRequest gameSaveRequest, PlaygroundUser principal) {
        Game game = getGameStrict(gameSaveRequest.getId());
        canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, game, PlaygroundResourceAction.UPDATE);

        game.setStartDate(gameSaveRequest.getStartDate());
        game.setEndDate(gameSaveRequest.getEndDate());
        game.setSportType(gameSaveRequest.getSportType());
        return gameRepository.save(game);
    }

    @Override
    public void deleteGame(Long id, PlaygroundUser principal) {
        Optional<Game> game = getGame(id);
        if (game.isEmpty()) {
            return;
        }
        canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, game.get(), PlaygroundResourceAction.DELETE);
        gameRepository.deleteById(id);
    }
}
