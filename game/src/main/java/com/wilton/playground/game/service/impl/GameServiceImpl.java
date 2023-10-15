package com.wilton.playground.game.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.repository.GameRepository;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.TeamInstanceService;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
public class GameServiceImpl implements GameService {
    private final GameRepository gameRepository;
    private final TeamInstanceService teamInstanceService;

    @Autowired
    public GameServiceImpl(GameRepository gameRepository, TeamInstanceService teamInstanceService) {
        this.gameRepository = gameRepository;
        this.teamInstanceService = teamInstanceService;
    }

    @Override
    public Optional<Game> getGame(Long id) {
        return gameRepository.findById(id);
    }

    @Override
    public List<Game> getGames(Set<Long> ids) {
        return gameRepository.findAllById(ids);
    }

    @Override
    @Transactional
    public Game saveGame(GameSaveRequest gameSaveRequest) {
        Game gameToSave;
        if (gameSaveRequest.getId() == null) {
            gameToSave = new Game(gameSaveRequest);
        } else {
            gameToSave = gameRepository.findById(gameSaveRequest.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameSaveRequest.getEndDate()));
            gameToSave.addGameSaveRequestData(gameSaveRequest);
        }
        Game savedGame = gameRepository.save(gameToSave);
        teamInstanceService.saveTeamInstances(savedGame, gameSaveRequest.getTeamInstanceSaveRequests());
        return savedGame;
    }

    @Override
    public void deleteGame(Long id) {
        gameRepository.deleteById(id);
    }
}
