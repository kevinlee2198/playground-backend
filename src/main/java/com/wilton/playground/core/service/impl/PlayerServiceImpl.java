package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformAction;
import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.*;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.PlayerSaveRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
    public Optional<Player> getPlayer(Long id, PlaygroundPrincipal principal) {
        Optional<Player> player = playerRepository.findById(id);
        player.ifPresent(value -> canUserPerformActionStrict(
                permissionService, principal, PLAYER_RESOURCE_NAME, value, PlaygroundResourceAction.READ));
        return player;
    }

    @Override
    public Optional<Player> getPlayer(Long id) {
        return playerRepository.findById(id);
    }

    @Override
    public Player getPlayerStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException {
        return getPlayer(id, principal)
                .orElseThrow(() -> new ResourceNotFoundException(PLAYER_RESOURCE_NAME, "id", id));
    }

    @Override
    public Player getPlayerStrict(Long id) throws ResourceNotFoundException {
        return getPlayer(id).orElseThrow(() -> new ResourceNotFoundException(PLAYER_RESOURCE_NAME, "id", id));
    }

    @Override
    public Optional<Player> getPlayer(PlaygroundPrincipal principal) {
        Optional<Player> player = playerRepository.findByCreatedBy(principal.id());
        player.ifPresent(value -> {
            if (!canUserPerformAction(
                    permissionService, principal, PLAYER_RESOURCE_NAME, value, PlaygroundResourceAction.READ)) {
                throw new AccessDeniedException("User cannot read " + PLAYER_RESOURCE_NAME);
            }
        });
        return player;
    }

    @Override
    public List<Player> getPlayers(Set<Long> ids) {
        return playerRepository.findAllById(ids);
    }

    @Override
    public Player savePlayer(PlayerSaveRequest playerSaveRequest, PlaygroundPrincipal principal) {
        // if id is null - check permission and do an insert
        // otherwise get the value from db, check the permission, and do an update
        return playerSaveRequest.getId() == null
                ? createPlayer(playerSaveRequest, principal)
                : updatePlayer(playerSaveRequest, principal);
    }

    private Player createPlayer(PlayerSaveRequest playerSaveRequest, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, PLAYER_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

        Player player = new Player();
        addSavePlayerRequestInfo(player, playerSaveRequest);

        return playerRepository.save(player);
    }

    private Player updatePlayer(PlayerSaveRequest playerSaveRequest, PlaygroundPrincipal principal) {
        Player existingPlayer = getPlayerStrict(playerSaveRequest.getId(), principal);
        canUserPerformActionStrict(
                permissionService, principal, PLAYER_RESOURCE_NAME, existingPlayer, PlaygroundResourceAction.UPDATE);

        addSavePlayerRequestInfo(existingPlayer, playerSaveRequest);

        return playerRepository.save(existingPlayer);
    }

    private void addSavePlayerRequestInfo(Player player, PlayerSaveRequest playerSaveRequest) {
        player.setFirstName(playerSaveRequest.getFirstName());
        player.setLastName(playerSaveRequest.getLastName());
        player.setAge(playerSaveRequest.getAge());
        player.setHeight(playerSaveRequest.getHeight());
        player.setWeight(playerSaveRequest.getWeight());
        player.setBiography(playerSaveRequest.getBiography());
    }

    @Override
    public void deletePlayer(Long id, PlaygroundPrincipal principal) {
        Optional<Player> player = getPlayer(id);
        if (player.isEmpty()) {
            return;
        }

        canUserPerformActionStrict(
                permissionService, principal, PLAYER_RESOURCE_NAME, player.get(), PlaygroundResourceAction.DELETE);
        playerRepository.deleteById(id);
    }
}
