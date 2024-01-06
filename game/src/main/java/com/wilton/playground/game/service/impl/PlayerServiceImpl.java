package com.wilton.playground.game.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PermissionService;
import com.wilton.playground.common.security.PlaygroundResourceAction;
import com.wilton.playground.common.security.PlaygroundRole;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.dto.PermissionAttribute;
import com.wilton.playground.common.security.dto.PermissionPrincipal;
import com.wilton.playground.common.security.dto.PermissionResource;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.service.PlayerService;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.Optional;

@Service
public class PlayerServiceImpl implements PlayerService {
    private final PlayerRepository playerRepository;
    private final PermissionService permissionService;
    private final ConversionService conversionService;

    @Autowired
    public PlayerServiceImpl(PlayerRepository playerRepository, PermissionService permissionService, ConversionService conversionService) {
        this.playerRepository = playerRepository;
        this.permissionService = permissionService;
        this.conversionService = conversionService;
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
        Player playerToSave = conversionService.convert(playerSaveRequest, Player.class);

        // if id is null - check permission and do an insert
        // otherwise get the value from db, check the permission, and do an update
        return playerToSave.getId() == null ?
                savePlayerInternal(principal, playerToSave, PlaygroundResourceAction.CREATE) :
                getPlayer(playerToSave.getId())
                        .map(player -> savePlayerInternal(principal, playerToSave, PlaygroundResourceAction.UPDATE))
                        .orElseThrow(() -> new ResourceNotFoundException(Player.class.getName(), "id", playerToSave.getId()));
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
        PermissionPrincipal permissionPrincipal = PermissionPrincipal.builder()
                .id(SecurityUtil.getPrincipalEmail(principal))
                .roles(Collections.singleton(PlaygroundRole.USER))
                .build();

        PermissionResource.Builder builder = PermissionResource.builder()
                .kind("player");
        if (player.getId() != null) {
            builder.id(player.getId().toString());
        }
        if (StringUtils.hasText(player.getCreatedBy())) {
            builder.attributes(Collections.singletonMap("owner", PermissionAttribute.stringValue(player.getCreatedBy())));
        }

        return permissionService.hasPermission(permissionPrincipal, new PermissionActionsOnResource(builder.build(), resourceAction)).get(resourceAction);
    }
}
