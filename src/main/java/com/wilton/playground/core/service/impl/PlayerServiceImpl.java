package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.CreatePlayerRequest;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlayerServiceImpl implements PlayerService {
    private static final String PLAYER_RESOURCE_NAME = "player";

    private final PlayerRepository playerRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;

    @Autowired
    public PlayerServiceImpl(
            PlayerRepository playerRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService) {
        this.playerRepository = playerRepository;
        this.playgroundUserRepository = playgroundUserRepository;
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
    public Optional<Player> getPlayer(Long id) {
        return playerRepository.findById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public Player getPlayerStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException {
        return getPlayer(id, principal)
                .orElseThrow(() -> new ResourceNotFoundException(PLAYER_RESOURCE_NAME, "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Player getPlayerStrict(Long id) throws ResourceNotFoundException {
        return getPlayer(id).orElseThrow(() -> new ResourceNotFoundException(PLAYER_RESOURCE_NAME, "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Player> getPlayer(PlaygroundPrincipal principal) {
        Optional<Player> player = playerRepository.findByPlaygroundUserId(principal.id());
        player.ifPresent(value -> {
            if (!SecurityUtil.canUserPerformAction(
                    permissionService,
                    principal,
                    PLAYER_RESOURCE_NAME,
                    value,
                    PlaygroundResourceAction.READ,
                    ResourceAttributeEnrichers.playerUser(
                            value.getPlaygroundUser().getId()))) {
                throw new AccessDeniedException("User cannot read " + PLAYER_RESOURCE_NAME);
            }
        });
        return player;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Player> getPlayers(Set<Long> ids, Scrollable scrollable) {
        return playerRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Player> getPlayersForUsers(Set<String> userIds, Scrollable scrollable) {
        return playerRepository.findByPlaygroundUserIdIn(
                userIds, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public Player createPlayer(CreatePlayerRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, PLAYER_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE, Map::of);

        Player player = new Player();
        player.setPlaygroundUser(playgroundUserRepository.getReferenceById(principal.id()));
        player.setFirstName(request.getFirstName());
        player.setLastName(request.getLastName());
        player.setAge(request.getAge());
        player.setHeight(request.getHeight());
        player.setWeight(request.getWeight());
        player.setBiography(request.getBiography());

        return playerRepository.save(player);
    }

    @Override
    @Transactional
    public Player updatePlayer(UpdatePlayerRequest request, PlaygroundPrincipal principal) {
        Player existingPlayer = getPlayerStrict(request.getId(), principal);
        canUserPerformActionStrict(
                permissionService,
                principal,
                PLAYER_RESOURCE_NAME,
                existingPlayer,
                PlaygroundResourceAction.UPDATE,
                ResourceAttributeEnrichers.subjectUser(existingPlayer.getCreatedBy()));

        callIfNotOmittedRejectNull(request.getFirstName(), existingPlayer::setFirstName, "firstName");
        callIfNotOmittedRejectNull(request.getLastName(), existingPlayer::setLastName, "lastName");
        callIfNotOmitted(request.getAge(), existingPlayer::setAge);
        callIfNotOmitted(request.getHeight(), existingPlayer::setHeight);
        callIfNotOmitted(request.getWeight(), existingPlayer::setWeight);
        callIfNotOmitted(request.getBiography(), existingPlayer::setBiography);

        return playerRepository.save(existingPlayer);
    }

    @Override
    @Transactional
    public Optional<Player> deletePlayer(Long id, PlaygroundPrincipal principal) {
        Optional<Player> player = getPlayer(id);
        player.ifPresent(foundPlayer -> {
            canUserPerformActionStrict(
                    permissionService,
                    principal,
                    PLAYER_RESOURCE_NAME,
                    foundPlayer,
                    PlaygroundResourceAction.DELETE,
                    ResourceAttributeEnrichers.subjectUser(foundPlayer.getCreatedBy()));
            playerRepository.deleteById(id);
        });
        return player;
    }
}
