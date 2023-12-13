package com.wilton.playground.game.service.impl;

import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.game.domain.Player;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.service.PlayerService;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.Jwt;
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
    public Optional<Player> getPlayer(Jwt principal) {
        return playerRepository.findByCreatedBy(SecurityUtil.getPrincipalEmail(principal));
    }

    @Override
    @Transactional
    public Player savePlayer(Jwt principal, PlayerSaveRequest playerSaveRequest) {
        return playerRepository.save(new Player(playerSaveRequest));
    }

    @Override
    @Transactional
    public void deletePlayer(Jwt principal, Long id) {
        playerRepository.deleteById(id);
    }
}
