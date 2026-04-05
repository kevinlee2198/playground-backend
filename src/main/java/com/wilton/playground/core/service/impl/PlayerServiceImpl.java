package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    @Transactional(readOnly = true)
    public Optional<Player> getPlayer(Long id, PlaygroundPrincipal principal) {
        Optional<Player> player = playerRepository.findById(id);
        player.ifPresent(value -> canUserPerformActionStrict(
                permissionService,
                principal,
                PLAYER_RESOURCE_NAME,
                value,
                PlaygroundResourceAction.READ,
                ResourceAttributeEnrichers.playerUser(value.getPlaygroundUser().getId())));
        return player;
    }

    @Override
    @Transactional(readOnly = true)
    public Player getPlayerStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException {
        return getPlayer(id, principal)
                .orElseThrow(() -> new ResourceNotFoundException(PLAYER_RESOURCE_NAME, "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Player> getPlayers(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal) {
        return playerRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Player> getPlayersForUsers(
            Set<String> userIds, Scrollable scrollable, PlaygroundPrincipal principal) {
        return playerRepository.findByPlaygroundUserIdIn(
                userIds, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public Player updatePlayer(UpdatePlayerRequest request, PlaygroundPrincipal principal) {
        Player existingPlayer = playerRepository
                .findByPlaygroundUserId(principal.id())
                .orElseThrow(() -> new ResourceNotFoundException(PLAYER_RESOURCE_NAME, "id", principal.id()));
        canUserPerformActionStrict(
                permissionService,
                principal,
                PLAYER_RESOURCE_NAME,
                existingPlayer,
                PlaygroundResourceAction.UPDATE,
                ResourceAttributeEnrichers.subjectUser(
                        existingPlayer.getPlaygroundUser().getId()));

        callIfNotOmitted(request.getAge(), existingPlayer::setAge);
        callIfNotOmitted(request.getHeight(), existingPlayer::setHeight);
        callIfNotOmitted(request.getWeight(), existingPlayer::setWeight);

        return playerRepository.save(existingPlayer);
    }
}
