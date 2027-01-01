package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.GamesOfFilter;
import com.wilton.playground.core.service.dto.event.GamesChangedEvent;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.event.GroupArchivedEvent;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGroupRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupRequest;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InvalidTimezoneException;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.CommunitySpecifications;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.CommunityNames;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.notification.service.ChatRoomService;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GroupServiceImpl implements GroupService {

    private static final Logger log = LoggerFactory.getLogger(GroupServiceImpl.class);

    static final String GROUP_RESOURCE_KIND = ResourceKinds.GROUP;

    private final GroupRepository groupRepository;
    private final MembershipService membershipService;
    private final InvitationRepository invitationRepository;
    private final InviteLinkRepository inviteLinkRepository;
    private final LeaguePermissionContext permissionContext;
    private final ChatRoomService chatRoomService;
    private final ApplicationEventPublisher eventPublisher;
    private final GameRepository gameRepository;
    private final GameService gameService;
    private final GameCommands gameCommands;
    private final GameSeriesService gameSeriesService;
    private final Communities communities;

    @Autowired
    GroupServiceImpl(
            GroupRepository groupRepository,
            MembershipService membershipService,
            InvitationRepository invitationRepository,
            InviteLinkRepository inviteLinkRepository,
            LeaguePermissionContext permissionContext,
            ChatRoomService chatRoomService,
            ApplicationEventPublisher eventPublisher,
            GameRepository gameRepository,
            GameService gameService,
            GameCommands gameCommands,
            GameSeriesService gameSeriesService,
            Communities communities) {
        this.groupRepository = groupRepository;
        this.membershipService = membershipService;
        this.invitationRepository = invitationRepository;
        this.inviteLinkRepository = inviteLinkRepository;
        this.permissionContext = permissionContext;
        this.chatRoomService = chatRoomService;
        this.eventPublisher = eventPublisher;
        this.gameRepository = gameRepository;
        this.gameService = gameService;
        this.gameCommands = gameCommands;
        this.gameSeriesService = gameSeriesService;
        this.communities = communities;
    }

    @Override
    @Transactional
    public Group createGroup(CreateGroupRequest request, PlaygroundPrincipal principal) {
        permissionContext.assertAllowed(
                principal,
                PermissionResource.builder().kind(GROUP_RESOURCE_KIND).build(),
                PlaygroundResourceAction.CREATE);

        Optional<Group> replayed = findCreatedGroup(request, principal);
        if (replayed.isPresent()) {
            return replayed.get();
        }

        String name = CommunityNames.stripped(request.name(), Group.MAX_NAME_LENGTH);
        validateTimezone(request.timezone());

        Group group = new Group();
        group.setName(name);
        group.setSportType(request.sportType());
        group.setSportSubtype(request.sportSubtype());
        group.setDescription(request.description());
        group.setTimezone(request.timezone());
        group.setCreatedByUserId(principal.id());
        group.setRequestId(request.requestId());
        Group saved = groupRepository.saveAndFlush(group);

        chatRoomService.createCommunityChatRoom(saved.getId(), "Group " + saved.getId(), principal.id());

        membershipService.join(
                CommunityKind.GROUP, saved.getId(), principal.id(), MembershipRole.ADMIN, principal.id());
        log.debug("Group {} created", saved.getId());
        principal.attributes().clear();
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Group> findCreatedGroup(CreateGroupRequest request, PlaygroundPrincipal principal) {
        Objects.requireNonNull(request.requestId(), "requestId");
        Optional<Group> created = communities.findCreated(Group.class, request.requestId(), principal);
        created.ifPresent(group -> requireReadable(group, principal));
        return created;
    }

    @Override
    @Transactional
    public Group updateGroup(UpdateGroupRequest request, PlaygroundPrincipal principal) {
        Group group = lockedReadableGroup(request.groupId(), principal);
        permissionContext.assertAllowed(
                principal, LeaguePermissionContext.groupResource(group.getId()), PlaygroundResourceAction.UPDATE);
        if (group.isArchived()) {
            throw new GroupArchivedException(group.getId());
        }

        boolean movesToAnotherTimeZone =
                request.timezone() != null && !request.timezone().equals(group.getTimezone());
        if (request.timezone() != null) {
            validateTimezone(request.timezone());
            group.setTimezone(request.timezone());
        }
        if (request.name() != null) {
            group.setName(CommunityNames.stripped(request.name(), Group.MAX_NAME_LENGTH));
        }
        if (request.description() != null) {
            group.setDescription(request.description());
        }

        Group saved = groupRepository.save(group);
        if (movesToAnotherTimeZone) {
            gameSeriesService.followTheGroupsTimeZone(saved, principal.id());
        }
        return saved;
    }

    @Override
    @Transactional
    public Group archiveGroup(Long groupId, PlaygroundPrincipal principal) {
        Group group = lockedReadableGroup(groupId, principal);
        permissionContext.assertAllowed(
                principal, LeaguePermissionContext.groupResource(group.getId()), PlaygroundResourceAction.ARCHIVE);
        if (group.isArchived()) {
            return group;
        }
        Instant now = Instant.now();
        group.setArchivedAt(now);
        Group saved = groupRepository.saveAndFlush(group);

        invitationRepository.revokeOpen(groupId, now, principal.id());
        inviteLinkRepository.revokeAll(groupId, now, principal.id());
        List<Long> cancelled =
                gameCommands.cancelForOwnerArchive(gameRepository.findComingIdsByGroupId(groupId, now), now);

        if (!cancelled.isEmpty()) {
            eventPublisher.publishEvent(
                    new GamesChangedEvent(groupId, principal.id(), Set.copyOf(cancelled), Set.of(), null));
        }
        eventPublisher.publishEvent(new GroupArchivedEvent(saved.getId()));
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Group> findReadable(Long groupId, PlaygroundPrincipal principal) {
        return groupRepository
                .findById(groupId)
                .filter(group -> permissionContext.isAllowed(
                        principal,
                        LeaguePermissionContext.groupResource(group.getId()),
                        PlaygroundResourceAction.READ));
    }

    @Override
    @Transactional(readOnly = true)
    public Group requireById(Long groupId) {
        return groupRepository.findById(groupId).orElseThrow(() -> new GroupNotFoundException(groupId));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Group> findMyGroups(PlaygroundPrincipal principal, MembershipRole role, Scrollable scrollable) {
        Specification<Group> mine = CommunitySpecifications.withMember(principal.id(), role);
        return groupRepository.findBy(
                mine,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Group> findAllByIds(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : groupRepository.findByIdIn(ids);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Group> findReadableByIds(Collection<Long> ids, PlaygroundPrincipal principal) {
        Map<Long, Group> readable = new HashMap<>();
        for (Group group : findAllByIds(ids)) {
            if (permissionContext.isAllowed(
                    principal, LeaguePermissionContext.groupResource(group.getId()), PlaygroundResourceAction.READ)) {
                readable.put(group.getId(), group);
            }
        }
        return readable;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> findGamesForGroup(
            Long groupId, GamesOfFilter filter, Scrollable scrollable, PlaygroundPrincipal principal) {
        if (!permissionContext.isAllowed(
                principal, LeaguePermissionContext.groupResource(groupId), PlaygroundResourceAction.READ)) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        if (filter.leagueTeamId() != null || filter.divisionId() != null || filter.needsResult() != null) {
            throw new InvalidRequestException();
        }
        return gameService.getGamesOfGroup(groupId, filter, scrollable);
    }

    private Group lockedReadableGroup(Long groupId, PlaygroundPrincipal principal) {
        Group group = requireById(groupId);
        communities.lock(group);
        requireReadable(group, principal);
        return group;
    }

    private void requireReadable(Group group, PlaygroundPrincipal principal) {
        permissionContext.requireReadable(
                principal,
                LeaguePermissionContext.groupResource(group.getId()),
                () -> new GroupNotFoundException(group.getId()));
    }

    private static void validateTimezone(String tz) {
        if (!TimeZones.isKnown(tz)) {
            throw new InvalidTimezoneException();
        }
    }
}
