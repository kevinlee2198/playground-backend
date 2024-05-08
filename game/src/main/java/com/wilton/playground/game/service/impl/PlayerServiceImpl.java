package com.wilton.playground.game.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PermissionService;
import com.wilton.playground.common.security.PlaygroundResourceAction;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.service.PlayerService;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class PlayerServiceImpl implements PlayerService {
    private final PlayerRepository playerRepository;
    private final PermissionService permissionService;

    @Autowired
    public PlayerServiceImpl(PlayerRepository playerRepository, PermissionService permissionService) {
        this.playerRepository = playerRepository;
        this.permissionService = permissionService;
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
    public Player savePlayer(Jwt principal, PlayerSaveRequest playerSaveRequest) {
        // if id is null - check permission and do an insert
        // otherwise get the value from db, check the permission, and do an update
        return playerSaveRequest.getId() == null ?
                savePlayerInternal(principal, addSaveInformationToPlayer(null, playerSaveRequest), PlaygroundResourceAction.CREATE) :
                getPlayer(playerSaveRequest.getId())
                        .map(player -> savePlayerInternal(principal, addSaveInformationToPlayer(player, playerSaveRequest), PlaygroundResourceAction.UPDATE))
                        .orElseThrow(() -> new ResourceNotFoundException(Player.class.getName(), "id", playerSaveRequest.getId()));
    }

    private Player addSaveInformationToPlayer(Player playerFromDb, PlayerSaveRequest playerSaveRequest) {
        if (playerFromDb == null) {
            playerFromDb = new Player();
        }

        playerFromDb.setId(playerSaveRequest.getId());
        playerFromDb.setFirstName(playerSaveRequest.getFirstName());
        playerFromDb.setLastName(playerSaveRequest.getLastName());
        playerFromDb.setAge(playerSaveRequest.getAge());
        playerFromDb.setHeight(playerSaveRequest.getHeight());
        playerFromDb.setWeight(playerSaveRequest.getWeight());
        return playerFromDb;
    }

    private Player savePlayerInternal(Jwt principal, Player playerToSave, PlaygroundResourceAction resourceAction) {
        if (canUserPerformAction(principal, playerToSave, resourceAction)) {
            return playerRepository.save(playerToSave);
        } else {
            throw new AccessDeniedException("Cannot save player");
        }
    }

    @Override
    public void deletePlayer(Jwt principal, Long id) {
        getPlayer(id).ifPresent(player -> deletePlayerInternal(principal, player));
    }

    private void deletePlayerInternal(Jwt principal, Player player) {
        if (canUserPerformAction(principal, player, PlaygroundResourceAction.DELETE)) {
            playerRepository.delete(player);
        } else {
            throw new AccessDeniedException("Cannot delete player");
        }
    }

    private boolean canUserPerformAction(Jwt principal, Player player, PlaygroundResourceAction resourceAction) {
        return true;
//        PermissionPrincipal permissionPrincipal = PermissionPrincipal.builder()
//                .id(SecurityUtil.getPrincipalEmail(principal))
//                .roles(Collections.singleton(PlaygroundRole.USER))
//                .build();
//
//        PermissionResource.Builder builder = PermissionResource.builder()
//                .kind("player");
//        if (player.getId() != null) {
//            builder.id(player.getId().toString());
//        }
//        if (StringUtils.hasText(player.getCreatedBy())) {
//            builder.attributes(Collections.singletonMap("owner", PermissionAttribute.stringValue(player.getCreatedBy())));
//        }
//
//        return permissionService.hasPermission(permissionPrincipal, new PermissionActionsOnResource(builder.build(), resourceAction)).get(resourceAction);
    }
}
