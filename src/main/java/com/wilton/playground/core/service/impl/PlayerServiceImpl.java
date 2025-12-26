package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformAction;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.*;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.PlayerSaveRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
public class PlayerServiceImpl implements PlayerService {
    private static final String PLAYER_RESOURCE_NAME = "player";

    private final PlayerRepository playerRepository;
    private final PermissionService permissionService;

    @Autowired
    public PlayerServiceImpl(PlayerRepository playerRepository, PermissionService permissionService) {
        this.playerRepository = playerRepository;
        this.permissionService = permissionService;
    }

    @Override
    public Optional<Player> getPlayer(Long id, PlaygroundUser principal) {
        Optional<Player> player = playerRepository.findById(id);
        player.ifPresent(value -> {
            if (!canUserPerformAction(
                    permissionService, principal, PLAYER_RESOURCE_NAME, value, PlaygroundResourceAction.READ)) {
                throw new AccessDeniedException("User cannot read " + PLAYER_RESOURCE_NAME);
            }
        });
        return player;
    }

    @Override
    public Player getPlayerStrict(Long id, PlaygroundUser principal) throws ResourceNotFoundException {
        return getPlayer(id, principal).orElseThrow(() -> new ResourceNotFoundException("player", "id", id));
    }

    @Override
    public Optional<Player> getPlayer(PlaygroundUser principal) {
        Optional<Player> player = playerRepository.findByCreatedBy(principal.getId());
        player.ifPresent(value -> {
            if (!canUserPerformAction(
                    permissionService, principal, PLAYER_RESOURCE_NAME, value, PlaygroundResourceAction.READ)) {
                throw new AccessDeniedException("User cannot read " + PLAYER_RESOURCE_NAME);
            }
        });
        return player;
    }

    @Override
    public Player savePlayer(PlayerSaveRequest playerSaveRequest, PlaygroundUser principal) {
        // if id is null - check permission and do an insert
        // otherwise get the value from db, check the permission, and do an update
        return playerSaveRequest.getId() == null
                ? createPlayer(playerSaveRequest, principal)
                : updatePlayer(playerSaveRequest, principal);
    }

    private Player createPlayer(PlayerSaveRequest playerSaveRequest, PlaygroundUser principal) {
        canUserPerformAction(permissionService, principal, PLAYER_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        Player player = new Player();
        player.setFirstName(playerSaveRequest.getFirstName());
        player.setLastName(playerSaveRequest.getLastName());
        player.setAge(playerSaveRequest.getAge());
        player.setHeight(playerSaveRequest.getHeight());
        player.setWeight(playerSaveRequest.getWeight());
        player.setBiography(playerSaveRequest.getBiography());

        return playerRepository.save(player);
    }

    private Player updatePlayer(PlayerSaveRequest playerSaveRequest, PlaygroundUser principal) {
        Player existingPlayer = getPlayerStrict(playerSaveRequest.getId(), principal);
        canUserPerformAction(
                permissionService, principal, PLAYER_RESOURCE_NAME, existingPlayer, PlaygroundResourceAction.UPDATE);

        existingPlayer.setFirstName(playerSaveRequest.getFirstName());
        existingPlayer.setLastName(playerSaveRequest.getLastName());
        existingPlayer.setAge(playerSaveRequest.getAge());
        existingPlayer.setHeight(playerSaveRequest.getHeight());
        existingPlayer.setWeight(playerSaveRequest.getWeight());
        existingPlayer.setBiography(playerSaveRequest.getBiography());

        return playerRepository.save(existingPlayer);
    }

    @Override
    public void deletePlayer(Long id, PlaygroundUser principal) {
        Optional<Player> player = getPlayer(id, principal);
        if (player.isEmpty()) {
            return;
        }
        canUserPerformAction(
                permissionService, principal, PLAYER_RESOURCE_NAME, player.get(), PlaygroundResourceAction.DELETE);
        playerRepository.deleteById(id);
    }
}
