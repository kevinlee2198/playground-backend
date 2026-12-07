package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupPlayer;
import com.wilton.playground.league.casual.repository.GroupPlayerRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.GroupPlayerService;
import com.wilton.playground.league.casual.service.dto.CreateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.GroupPlayerNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GroupPlayerServiceImpl implements GroupPlayerService {

    private static final Logger log = LoggerFactory.getLogger(GroupPlayerServiceImpl.class);

    static final String GROUP_PLAYER_RESOURCE_KIND = ResourceKinds.GROUP_PLAYER;

    private final GroupPlayerRepository playerRepository;
    private final GroupRepository groupRepository;
    private final LeaguePermissionContext permissionContext;
    private final OwnerArchiveGate ownerArchiveGate;

    @Autowired
    public GroupPlayerServiceImpl(
            GroupPlayerRepository playerRepository,
            GroupRepository groupRepository,
            LeaguePermissionContext permissionContext,
            OwnerArchiveGate ownerArchiveGate) {
        this.playerRepository = playerRepository;
        this.groupRepository = groupRepository;
        this.permissionContext = permissionContext;
        this.ownerArchiveGate = ownerArchiveGate;
    }

    @Override
    @Transactional
    public GroupPlayer createPlaceholderPlayer(
            CreateGroupPlaceholderPlayerRequest request, PlaygroundPrincipal principal) {
        Group group = requireReadableGroup(request.groupId(), principal);
        assertGroupAllowed(
                principal, playerResource(null, attrsFor(group)), group.getId(), PlaygroundResourceAction.CREATE);
        ownerArchiveGate.requireNotArchived(OwnerType.GROUP, group.getId());

        GroupPlayer player = new GroupPlayer();
        player.setGroupId(group.getId());
        player.setUserId(null);
        player.setDisplayName(request.displayName());
        player.setStatus(PlayerStatus.ACTIVE);
        GroupPlayer saved = playerRepository.save(player);
        log.debug("Placeholder GroupPlayer {} created in group {}", saved.getId(), group.getId());
        return saved;
    }

    @Override
    @Transactional
    public GroupPlayer updatePlaceholderPlayer(
            UpdateGroupPlaceholderPlayerRequest request, PlaygroundPrincipal principal) {
        GroupPlayer player = requireById(request.playerId());
        Group group = requireReadablePlayerGroup(player, principal);
        assertGroupAllowed(
                principal,
                playerResource(player.getId(), attrsFor(group)),
                group.getId(),
                PlaygroundResourceAction.UPDATE);
        ownerArchiveGate.requireNotArchived(OwnerType.GROUP, group.getId());

        if (player.getUserId() != null) {
            throw new IllegalArgumentException("GroupPlayer " + player.getId()
                    + " is backed by a real user; updatePlaceholderPlayer is not allowed");
        }
        if (request.displayName() != null) {
            player.setDisplayName(request.displayName());
        }
        return playerRepository.save(player);
    }

    @Override
    @Transactional
    public void deletePlaceholderPlayer(Long playerId, PlaygroundPrincipal principal) {
        GroupPlayer player = requireById(playerId);
        Group group = requireReadablePlayerGroup(player, principal);
        assertGroupAllowed(
                principal,
                playerResource(player.getId(), attrsFor(group)),
                group.getId(),
                PlaygroundResourceAction.DELETE);
        ownerArchiveGate.requireNotArchived(OwnerType.GROUP, group.getId());

        if (player.getUserId() != null) {
            throw new IllegalArgumentException(
                    "GroupPlayer " + player.getId() + " is backed by a real user; use removeGroupPlayer instead");
        }
        playerRepository.delete(player);
    }

    @Override
    @Transactional
    public GroupPlayer removeGroupPlayer(Long playerId, PlaygroundPrincipal principal) {
        GroupPlayer player = requireById(playerId);
        Group group = requireReadablePlayerGroup(player, principal);
        assertGroupAllowed(
                principal,
                playerResource(player.getId(), attrsFor(group)),
                group.getId(),
                PlaygroundResourceAction.REMOVE);
        ownerArchiveGate.requireNotArchived(OwnerType.GROUP, group.getId());

        if (player.getStatus() == PlayerStatus.REMOVED) {
            return player;
        }
        player.setStatus(PlayerStatus.REMOVED);
        return playerRepository.save(player);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GroupPlayer> findPlayers(Long groupId, PlayerStatus status, Scrollable scrollable) {
        if (status != null) {
            return playerRepository.findByGroupIdAndStatus(
                    groupId, status, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        return playerRepository.findByGroupId(groupId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    private GroupPlayer requireById(Long playerId) {
        return playerRepository.findById(playerId).orElseThrow(() -> new GroupPlayerNotFoundException(playerId));
    }

    private Group requireGroup(Long groupId) {
        return groupRepository.findById(groupId).orElseThrow(() -> new GroupNotFoundException(groupId));
    }

    private Group requireReadablePlayerGroup(GroupPlayer player, PlaygroundPrincipal principal) {
        Group group = requireGroup(player.getGroupId());
        permissionContext.requireReadable(
                principal,
                playerResource(player.getId(), attrsFor(group)),
                () -> new GroupPlayerNotFoundException(player.getId()));
        return group;
    }

    private Group requireReadableGroup(Long groupId, PlaygroundPrincipal principal) {
        Group group = requireGroup(groupId);
        PermissionResource resource = PermissionResource.builder()
                .kind(ResourceKinds.GROUP)
                .id(groupId.toString())
                .attributes(permissionContext.ownerAttributes(OwnerType.GROUP, groupId))
                .build();
        permissionContext.requireReadable(principal, resource, () -> new GroupNotFoundException(groupId));
        return group;
    }

    private void assertGroupAllowed(
            PlaygroundPrincipal principal, PermissionResource resource, Long groupId, PlaygroundResourceAction action) {
        try {
            permissionContext.assertAllowed(principal, resource, action);
        } catch (AccessDeniedException e) {
            throw new InsufficientGroupRoleException(groupId, "GROUP_ADMIN");
        }
    }

    private PermissionResource playerResource(Long id, Map<String, PermissionAttribute> attrs) {
        return PermissionResource.builder()
                .kind(GROUP_PLAYER_RESOURCE_KIND)
                .id(id == null ? null : id.toString())
                .attributes(attrs)
                .build();
    }

    private Map<String, PermissionAttribute> attrsFor(Group group) {
        return Map.of("groupId", PermissionAttribute.stringValue(group.getId().toString()));
    }
}
