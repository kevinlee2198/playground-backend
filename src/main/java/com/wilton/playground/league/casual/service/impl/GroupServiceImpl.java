package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.domain.GroupVisibility;
import com.wilton.playground.league.casual.event.GroupArchivedEvent;
import com.wilton.playground.league.casual.event.GroupCreatedEvent;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent.MembershipAdded;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGroupRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupRequest;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InvalidTimezoneException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.league.shared.api.GroupChatRoomLookup;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.SlugGenerationService;
import com.wilton.playground.notification.domain.CasualGroupChatRoom;
import com.wilton.playground.notification.service.ChatRoomService;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GroupServiceImpl implements GroupService, GroupChatRoomLookup {

    private static final Logger log = LoggerFactory.getLogger(GroupServiceImpl.class);

    static final String GROUP_RESOURCE_KIND = ResourceKinds.GROUP;

    private final GroupRepository groupRepository;
    private final GroupMembershipRepository membershipRepository;
    private final GameSeriesRepository gameSeriesRepository;
    private final InvitationRepository invitationRepository;
    private final InviteLinkRepository inviteLinkRepository;
    private final SlugGenerationService slugGenerationService;
    private final LeaguePermissionContext permissionContext;
    private final ChatRoomService chatRoomService;
    private final ApplicationEventPublisher eventPublisher;
    private final GameRepository gameRepository;
    private final GameLifecycleService gameLifecycleService;

    @Autowired
    public GroupServiceImpl(
            GroupRepository groupRepository,
            GroupMembershipRepository membershipRepository,
            GameSeriesRepository gameSeriesRepository,
            InvitationRepository invitationRepository,
            InviteLinkRepository inviteLinkRepository,
            SlugGenerationService slugGenerationService,
            LeaguePermissionContext permissionContext,
            ChatRoomService chatRoomService,
            ApplicationEventPublisher eventPublisher,
            GameRepository gameRepository,
            GameLifecycleService gameLifecycleService) {
        this.groupRepository = groupRepository;
        this.membershipRepository = membershipRepository;
        this.gameSeriesRepository = gameSeriesRepository;
        this.invitationRepository = invitationRepository;
        this.inviteLinkRepository = inviteLinkRepository;
        this.slugGenerationService = slugGenerationService;
        this.permissionContext = permissionContext;
        this.chatRoomService = chatRoomService;
        this.eventPublisher = eventPublisher;
        this.gameRepository = gameRepository;
        this.gameLifecycleService = gameLifecycleService;
    }

    @Override
    @Transactional
    public Group createGroup(CreateGroupRequest request, PlaygroundPrincipal principal) {
        validateTimezone(request.timezone());

        permissionContext.assertAllowed(principal, resource(null, Map.of()), PlaygroundResourceAction.CREATE);

        String slug = slugGenerationService.generateSlug(
                request.name(), OwnerType.GROUP, candidate -> !groupRepository.existsBySlug(candidate));

        Group group = new Group();
        group.setSlug(slug);
        group.setName(request.name());
        group.setSportType(request.sportType());
        group.setSportSubtype(request.sportSubtype());
        group.setDescription(request.description());
        group.setVisibility(request.visibility() != null ? request.visibility() : GroupVisibility.UNLISTED);
        group.setStatus(GroupStatus.ACTIVE);
        group.setTimezone(request.timezone());
        group.setCreatedByUserId(principal.id());
        Group saved = groupRepository.save(group);

        CasualGroupChatRoom chatRoom = chatRoomService.createCasualGroupChatRoom(saved.getId(), principal.id());
        saved.setChatRoomId(chatRoom.getId());
        saved = groupRepository.save(saved);

        GroupMembership creatorMembership = new GroupMembership();
        creatorMembership.setGroupId(saved.getId());
        creatorMembership.setUserId(principal.id());
        creatorMembership.setRole(GroupRole.ADMIN);
        creatorMembership.setInvitedById(principal.id());
        creatorMembership.setAcceptedAt(Instant.now());
        membershipRepository.save(creatorMembership);

        eventPublisher.publishEvent(new GroupCreatedEvent(saved.getId(), chatRoom.getId(), principal.id()));
        eventPublisher.publishEvent(new GroupMembershipChangedEvent(
                saved.getId(),
                List.of(new MembershipAdded(principal.id(), GroupRole.ADMIN)),
                List.of(),
                List.of(),
                principal.id()));
        log.debug("Group {} created", saved.getId());
        principal.attributes().clear();
        return saved;
    }

    @Override
    @Transactional
    public Group updateGroup(UpdateGroupRequest request, PlaygroundPrincipal principal) {
        Group group = requireReadableGroup(request.groupId(), principal);
        permissionContext.assertAllowed(
                principal, resource(group.getId(), attrsFor(group)), PlaygroundResourceAction.UPDATE);
        if (group.getStatus() == GroupStatus.ARCHIVED) {
            throw new GroupArchivedException(group.getId());
        }

        if (request.expectedVersion() != null && !request.expectedVersion().equals(group.getVersion())) {
            throw new StaleWriteException("Group", group.getId());
        }
        if (request.timezone() != null) {
            validateTimezone(request.timezone());
            group.setTimezone(request.timezone());
        }
        if (request.name() != null) {
            group.setName(request.name());
        }
        if (request.description() != null) {
            group.setDescription(request.description());
        }

        try {
            return groupRepository.save(group);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new StaleWriteException("Group", group.getId());
        }
    }

    @Override
    @Transactional
    public Group archiveGroup(Long groupId, PlaygroundPrincipal principal) {
        Group group = requireReadableGroup(groupId, principal);
        permissionContext.assertAllowed(
                principal, resource(group.getId(), attrsFor(group)), PlaygroundResourceAction.ARCHIVE);
        if (group.getStatus() == GroupStatus.ARCHIVED) {
            return group;
        }
        group.setStatus(GroupStatus.ARCHIVED);
        Group saved = groupRepository.saveAndFlush(group);
        Instant now = Instant.now();

        List<GameSeries> activeSeries =
                gameSeriesRepository.findByGroupIdAndStatusOrderByIdAsc(groupId, GameSeriesStatus.ACTIVE);
        for (GameSeries series : activeSeries) {
            series.setStatus(GameSeriesStatus.ENDED);
        }
        gameSeriesRepository.saveAll(activeSeries);
        List<Long> cascadedSeriesIds =
                activeSeries.stream().map(GameSeries::getId).toList();

        invitationRepository.revokePendingForOwner(
                OwnerType.GROUP, groupId, InvitationStatus.SENT, InvitationStatus.REVOKED, now, principal.id());
        inviteLinkRepository.revokeActiveForOwner(OwnerType.GROUP, groupId, now, principal.id());
        gameLifecycleService.cancelForOwnerArchive(
                gameRepository.findIdsByGroupIdAndGameStatusAndStartDateAfter(groupId, GameStatus.SCHEDULED, now),
                now,
                principal.id());

        eventPublisher.publishEvent(new GroupArchivedEvent(saved.getId(), cascadedSeriesIds));
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Group> resolveByIdOrSlug(String idOrSlug, PlaygroundPrincipal principal) {
        if (idOrSlug == null || idOrSlug.isBlank()) {
            return Optional.empty();
        }
        Optional<Group> group = tryResolveById(idOrSlug).or(() -> groupRepository.findBySlug(idOrSlug));
        return group.filter(g -> principal != null
                && permissionContext.isAllowed(
                        principal, resource(g.getId(), attrsFor(g)), PlaygroundResourceAction.READ));
    }

    @Override
    @Transactional(readOnly = true)
    public Group requireById(Long groupId) {
        return groupRepository.findById(groupId).orElseThrow(() -> new GroupNotFoundException(groupId));
    }

    @Override
    @Transactional(readOnly = true)
    public Long getChatRoomId(long groupId) {
        return groupRepository.findById(groupId).map(Group::getChatRoomId).orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Group> findMyGroups(PlaygroundPrincipal principal, GroupRole role, Scrollable scrollable) {
        List<GroupMembership> memberships = role == null
                ? membershipRepository.findByUserIdAndDepartedAtIsNull(principal.id())
                : membershipRepository
                        .findByUserIdAndRoleAndDepartedAtIsNull(
                                principal.id(), role, ScrollPosition.keyset(), scrollable.limit(), scrollable.sort())
                        .stream()
                        .toList();
        if (memberships.isEmpty()) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        List<Long> groupIds =
                memberships.stream().map(GroupMembership::getGroupId).toList();
        List<Group> groups = groupRepository.findByIdIn(groupIds).stream()
                .sorted((a, b) -> Long.compare(b.getId(), a.getId()))
                .toList();
        return Window.from(groups, _ -> ScrollPosition.keyset(), false);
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
                    principal, resource(group.getId(), attrsFor(group)), PlaygroundResourceAction.READ)) {
                readable.put(group.getId(), group);
            }
        }
        return readable;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> findGamesForGroup(
            Long groupId, GameStatus status, Scrollable scrollable, PlaygroundPrincipal principal) {
        Map<String, PermissionAttribute> attrs = Map.of("groupId", PermissionAttribute.stringValue(groupId.toString()));
        if (!permissionContext.isAllowed(principal, resource(groupId, attrs), PlaygroundResourceAction.READ)) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        return status == null
                ? gameRepository.findByGroupId(groupId, scrollable.position(), scrollable.limit(), scrollable.sort())
                : gameRepository.findByGroupIdAndGameStatus(
                        groupId, status, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    private Group requireReadableGroup(Long groupId, PlaygroundPrincipal principal) {
        Group group = requireById(groupId);
        permissionContext.requireReadable(
                principal, resource(group.getId(), attrsFor(group)), () -> new GroupNotFoundException(groupId));
        return group;
    }

    private Optional<Group> tryResolveById(String idOrSlug) {
        try {
            return groupRepository.findById(Long.parseLong(idOrSlug));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static void validateTimezone(String tz) {
        if (tz == null || tz.isBlank()) {
            throw new InvalidTimezoneException(tz);
        }
        try {
            ZoneId.of(tz);
        } catch (DateTimeException e) {
            throw new InvalidTimezoneException(tz);
        }
    }

    private PermissionResource resource(Long id, Map<String, PermissionAttribute> attrs) {
        return PermissionResource.builder()
                .kind(GROUP_RESOURCE_KIND)
                .id(id == null ? null : id.toString())
                .attributes(attrs)
                .build();
    }

    private Map<String, PermissionAttribute> attrsFor(Group group) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("groupId", PermissionAttribute.stringValue(group.getId().toString()));
        return attrs;
    }
}
