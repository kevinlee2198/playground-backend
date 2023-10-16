package com.wilton.playground.game.service.impl;

import com.wilton.playground.game.domain.Player;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.service.PlayerService;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class PlayerServiceImpl implements PlayerService {
    private final PlayerRepository playerRepository;

    @Autowired
    public PlayerServiceImpl(PlayerRepository playerRepository) {
        this.playerRepository = playerRepository;
    }

    @Override
    public Optional<Player> getPlayer(Long id) {
        return playerRepository.findById(id);
    }

    @Override
    public Optional<Player> getPlayer(String email) {
        return playerRepository.findByCreatedBy(email);
    }

    @Override
    @Transactional
    public Player savePlayer(PlayerSaveRequest playerSaveRequest) {
        return playerRepository.save(new Player(playerSaveRequest));
    }

    @Override
    public void deletePlayer(Long id) {
        playerRepository.deleteById(id);
    }
}
