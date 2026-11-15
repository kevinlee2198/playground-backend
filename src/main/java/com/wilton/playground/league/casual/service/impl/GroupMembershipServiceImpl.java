package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent.MembershipAdded;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent.RoleChange;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.GroupMembershipService;
import com.wilton.playground.league.casual.service.OccurrenceRsvpService;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.shared.api.GroupMembershipFacade;
import com.wilton.playground.league.shared.domain.DepartureReason;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GroupMembershipServiceImpl implements GroupMembershipService, GroupMembershipFacade {

    private static final Logger log = LoggerFactory.getLogger(GroupMembershipServiceImpl.class);

    static final String MEMBERSHIP_RESOURCE_KIND = ResourceKinds.GROUP_MEMBERSHIP;

    private final GroupMembershipRepository membershipRepository;
    private final GroupRepository groupRepository;
    private final LeaguePermissionContext permissionContext;
    private final OccurrenceRsvpService occurrenceRsvpService;
    private final OwnerArchiveGate ownerArchiveGate;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public GroupMembershipServiceImpl(
            GroupMembershipRepository membershipRepository,
            GroupRepository groupRepository,
            LeaguePermissionContext permissionContext,
            OccurrenceRsvpService occurrenceRsvpService,
            OwnerArchiveGate ownerArchiveGate,
            ApplicationEventPublisher eventPublisher) {
        this.membershipRepository = membershipRepository;
        this.groupRepository = groupRepository;
        this.permissionContext = permissionContext;
        this.occurrenceRsvpService = occurrenceRsvpService;
        this.ownerArchiveGate = ownerArchiveGate;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Facade entry bridging the primitive-long signature of {@link GroupMembershipFacade} to the
     * service's typed method. Called from {@code InvitationService.acceptInvitation}.
     */
    @Override
    @Transactional
    public void createOrReactivate(long groupId, long userId, GroupRole role, long invitedById) {
        createOrReactivate(Long.valueOf(groupId), Long.valueOf(userId), role, Long.valueOf(invitedById));
    }

    @Override
    @Transactional
    public GroupMembership createOrReactivate(Long groupId, Long userId, GroupRole role, Long invitedById) {
        requireGroup(groupId);
        ownerArchiveGate.requireNotArchived(OwnerType.GROUP, groupId);

        Optional<GroupMembership> active =
                membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(groupId, userId);
        if (active.isPresent()) {
            return active.get();
        }

        GroupMembership membership = new GroupMembership();
        membership.setGroupId(groupId);
        membership.setUserId(userId);
        membership.setRole(role);
        membership.setInvitedById(invitedById);
        membership.setAcceptedAt(Instant.now());
        GroupMembership saved = membershipRepository.save(membership);

        eventPublisher.publishEvent(new GroupMembershipChangedEvent(
                groupId, List.of(new MembershipAdded(userId, role)), List.of(), List.of(), invitedById));
        log.debug("Membership added: group={}, user={}, role={}", groupId, userId, role);
        return saved;
    }

    @Override
    @Transactional
    public GroupMembership addMember(Long groupId, Long userId, GroupRole role, PlaygroundPrincipal principal) {
        Group group = requireGroup(groupId);
        // Admin gate: only group admins may add members directly. The invitation-accept flow does
        // NOT come through here — it calls createOrReactivate via the facade, where the invitee is
        // authorized by the invitation token, not by an admin role.
        permissionContext.assertAllowed(principal, addMembershipResource(userId, group), PlaygroundResourceAction.ADD);
        return createOrReactivate(groupId, userId, role, principal.id());
    }

    @Override
    @Transactional
    public GroupMembership promoteToGroupAdmin(Long groupId, Long userId, PlaygroundPrincipal principal) {
        return changeRole(groupId, userId, GroupRole.ADMIN, principal, PlaygroundResourceAction.PROMOTE);
    }

    @Override
    @Transactional
    public GroupMembership demoteFromGroupAdmin(Long groupId, Long userId, PlaygroundPrincipal principal) {
        return changeRole(groupId, userId, GroupRole.MEMBER, principal, PlaygroundResourceAction.DEMOTE);
    }

    @Override
    @Transactional
    public GroupMembership removeGroupMember(Long groupId, Long userId, PlaygroundPrincipal principal) {
        Group group = requireGroup(groupId);
        GroupMembership member = requireActive(groupId, userId);
        permissionContext.assertAllowed(principal, membershipResource(member, group), PlaygroundResourceAction.REMOVE);
        if (member.getRole() == GroupRole.ADMIN) {
            requireNotSoleAdmin(groupId);
        }
        member.setDepartedAt(Instant.now());
        member.setDepartureReason(DepartureReason.REMOVED);
        GroupMembership saved = membershipRepository.save(member);
        occurrenceRsvpService.dropRsvpsForDepartedMember(groupId, userId);
        eventPublisher.publishEvent(
                new GroupMembershipChangedEvent(groupId, List.of(), List.of(userId), List.of(), principal.id()));
        clearOwnRoleMemo(userId, principal);
        return saved;
    }

    @Override
    @Transactional
    public GroupMembership leaveGroup(Long groupId, PlaygroundPrincipal principal) {
        Group group = requireGroup(groupId);
        GroupMembership member = requireActive(groupId, principal.id());
        permissionContext.assertAllowed(principal, membershipResource(member, group), PlaygroundResourceAction.LEAVE);
        if (member.getRole() == GroupRole.ADMIN) {
            requireNotSoleAdmin(groupId);
        }
        member.setDepartedAt(Instant.now());
        member.setDepartureReason(DepartureReason.LEFT);
        GroupMembership saved = membershipRepository.save(member);
        occurrenceRsvpService.dropRsvpsForDepartedMember(groupId, principal.id());
        eventPublisher.publishEvent(new GroupMembershipChangedEvent(
                groupId, List.of(), List.of(principal.id()), List.of(), principal.id()));
        principal.attributes().clear();
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GroupMembership> findMembers(
            Long groupId, GroupRole role, MembershipState state, Scrollable scrollable) {
        if (state == MembershipState.DEPARTED) {
            return membershipRepository.findByGroupIdAndDepartedAtIsNotNull(
                    groupId, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        if (role != null) {
            return membershipRepository.findByGroupIdAndRoleAndDepartedAtIsNull(
                    groupId, role, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        return membershipRepository.findByGroupIdAndDepartedAtIsNull(
                groupId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, GroupMembership> findActiveForUserByGroups(Collection<Long> groupIds, Long userId) {
        if (groupIds.isEmpty()) {
            return Map.of();
        }
        List<GroupMembership> rows = membershipRepository.findByGroupIdInAndUserIdAndDepartedAtIsNull(groupIds, userId);
        Map<Long, GroupMembership> result = new HashMap<>();
        for (GroupMembership row : rows) {
            result.put(row.getGroupId(), row);
        }
        return result;
    }

    private GroupMembership changeRole(
            Long groupId,
            Long userId,
            GroupRole newRole,
            PlaygroundPrincipal principal,
            PlaygroundResourceAction action) {
        Group group = requireGroup(groupId);
        GroupMembership member = requireActive(groupId, userId);
        permissionContext.assertAllowed(principal, membershipResource(member, group), action);
        // Auth-first (spec §3.1): the sole-admin guard runs only after Cerbos allows the demote,
        // so a non-admin cannot probe admin cardinality via the LastAdminError branch.
        if (action == PlaygroundResourceAction.DEMOTE && member.getRole() == GroupRole.ADMIN) {
            requireNotSoleAdmin(groupId);
        }
        if (member.getRole() == newRole) {
            return member;
        }
        member.setRole(newRole);
        GroupMembership saved = membershipRepository.save(member);
        eventPublisher.publishEvent(new GroupMembershipChangedEvent(
                groupId, List.of(), List.of(), List.of(new RoleChange(userId, newRole)), principal.id()));
        clearOwnRoleMemo(userId, principal);
        return saved;
    }

    /**
     * The caller's league/group/org roles are memoised on the request principal; when the write targeted the
     * caller, drop the memo so the same request's field resolvers re-load the post-write roles.
     */
    private static void clearOwnRoleMemo(Long userId, PlaygroundPrincipal principal) {
        if (userId.equals(principal.id())) {
            principal.attributes().clear();
        }
    }

    private Group requireGroup(Long groupId) {
        return groupRepository.findById(groupId).orElseThrow(() -> new GroupNotFoundException(groupId));
    }

    private GroupMembership requireActive(Long groupId, Long userId) {
        return membershipRepository
                .findByGroupIdAndUserIdAndDepartedAtIsNull(groupId, userId)
                .orElseThrow(() -> new GroupNotFoundException(groupId));
    }

    private void requireNotSoleAdmin(Long groupId) {
        if (membershipRepository.countByGroupIdAndRoleAndDepartedAtIsNull(groupId, GroupRole.ADMIN) <= 1) {
            throw new LastAdminException("Group", groupId);
        }
    }

    private Map<String, PermissionAttribute> membershipAttributes(Long userId, Group group) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("groupId", PermissionAttribute.stringValue(group.getId().toString()));
        attrs.put("userId", PermissionAttribute.stringValue(userId.toString()));
        return attrs;
    }

    private PermissionResource membershipResource(GroupMembership member, Group group) {
        return PermissionResource.builder()
                .kind(MEMBERSHIP_RESOURCE_KIND)
                .id(member.getId().toString())
                .attributes(membershipAttributes(member.getUserId(), group))
                .build();
    }

    /**
     * Resource for the {@code add} action — no membership row exists yet, so there is no id.
     * Carries {@code groupId} so the {@code group_admin} derived role resolves.
     */
    private PermissionResource addMembershipResource(Long userId, Group group) {
        return PermissionResource.builder()
                .kind(MEMBERSHIP_RESOURCE_KIND)
                .attributes(membershipAttributes(userId, group))
                .build();
    }
}
