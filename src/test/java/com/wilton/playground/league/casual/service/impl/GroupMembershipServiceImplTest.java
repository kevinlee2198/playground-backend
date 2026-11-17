package com.wilton.playground.league.casual.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.domain.GroupVisibility;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent.MembershipAdded;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent.RoleChange;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.GroupMembershipService.MembershipState;
import com.wilton.playground.league.casual.service.OccurrenceRsvpService;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.shared.domain.DepartureReason;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class GroupMembershipServiceImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long GROUP_ID = 99L;
    private static final Long TARGET_USER_ID = 500L;

    @Mock
    private GroupMembershipRepository membershipRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private OccurrenceRsvpService occurrenceRsvpService;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    private GroupMembershipServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GroupMembershipServiceImpl(
                membershipRepository,
                groupRepository,
                permissionContext,
                occurrenceRsvpService,
                ownerArchiveGate,
                eventPublisher);
        when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group()));
        when(membershipRepository.save(any(GroupMembership.class))).thenAnswer(inv -> {
            GroupMembership m = inv.getArgument(0);
            if (m.getId() == null) {
                m.setId(999L);
            }
            return m;
        });
        doNothing().when(permissionContext).assertAllowed(any(), any(), any());
    }

    private static Group group() {
        Group group = new Group();
        group.setId(GROUP_ID);
        group.setSlug("my-group");
        group.setName("My Group");
        group.setVisibility(GroupVisibility.UNLISTED);
        group.setStatus(GroupStatus.ACTIVE);
        group.setTimezone("America/New_York");
        group.setCreatedByUserId(CALLER_ID);
        return group;
    }

    private static GroupMembership membership(Long userId, GroupRole role) {
        GroupMembership membership = new GroupMembership();
        membership.setId(321L);
        membership.setGroupId(GROUP_ID);
        membership.setUserId(userId);
        membership.setRole(role);
        membership.setAcceptedAt(Instant.now());
        return membership;
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                CALLER_ID,
                "user7",
                "u7@example.com",
                "First",
                "Last",
                "User 7",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private void stubActive(Long userId, GroupRole role) {
        when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, userId))
                .thenReturn(Optional.of(membership(userId, role)));
    }

    @Nested
    class AddMember {

        @Test
        void nonAdmin_deniedBeforeAnyWrite() {
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.ADD));

            // addGroupMember must gate on the Cerbos `add` rule (group admin) — the PR-7 followup
            // found League shipped without this check. Denial happens before any write.
            assertThatThrownBy(() -> service.addMember(GROUP_ID, TARGET_USER_ID, GroupRole.MEMBER, principal()))
                    .isInstanceOf(AccessDeniedException.class);

            verify(membershipRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void admin_createsActiveMembershipAfterAuthorization() {
            when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, TARGET_USER_ID))
                    .thenReturn(Optional.empty());

            GroupMembership result = service.addMember(GROUP_ID, TARGET_USER_ID, GroupRole.MEMBER, principal());

            assertThat(result.getUserId()).isEqualTo(TARGET_USER_ID);
            assertThat(result.getRole()).isEqualTo(GroupRole.MEMBER);
            assertThat(result.getInvitedById()).isEqualTo(CALLER_ID);
            verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.ADD));
            verify(membershipRepository).save(any(GroupMembership.class));
        }

        @Test
        void archived_admin_throwsGroupArchived_afterAdd() {
            doThrow(new GroupArchivedException(GROUP_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.GROUP, GROUP_ID);

            assertThatThrownBy(() -> service.addMember(GROUP_ID, TARGET_USER_ID, GroupRole.MEMBER, principal()))
                    .isInstanceOf(GroupArchivedException.class)
                    .hasMessage("Group 99 is archived");

            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.ADD));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, GROUP_ID);
            verify(membershipRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void archived_nonAdmin_throwsAccessDenied_gateNeverCalled() {
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.ADD));
            doThrow(new GroupArchivedException(GROUP_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.GROUP, GROUP_ID);

            assertThatThrownBy(() -> service.addMember(GROUP_ID, TARGET_USER_ID, GroupRole.MEMBER, principal()))
                    .isInstanceOf(AccessDeniedException.class);

            verifyNoInteractions(ownerArchiveGate);
        }

        @Test
        void archived_existingMember_throwsGroupArchived() {
            stubActive(TARGET_USER_ID, GroupRole.MEMBER);
            doThrow(new GroupArchivedException(GROUP_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.GROUP, GROUP_ID);

            assertThatThrownBy(() -> service.addMember(GROUP_ID, TARGET_USER_ID, GroupRole.MEMBER, principal()))
                    .isInstanceOf(GroupArchivedException.class);
        }
    }

    @Nested
    class CreateOrReactivate {

        @Test
        void createOrReactivate_gateBeforeLookupBeforeSave() {
            when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, TARGET_USER_ID))
                    .thenReturn(Optional.empty());

            service.createOrReactivate(GROUP_ID, TARGET_USER_ID, GroupRole.MEMBER, CALLER_ID);

            InOrder order = inOrder(ownerArchiveGate, membershipRepository);
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, GROUP_ID);
            order.verify(membershipRepository).findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, TARGET_USER_ID);
            order.verify(membershipRepository).save(any(GroupMembership.class));
        }

        @Test
        void activeRowExists_returnsItWithoutInsertOrEvent() {
            GroupMembership existing = membership(TARGET_USER_ID, GroupRole.MEMBER);
            when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, TARGET_USER_ID))
                    .thenReturn(Optional.of(existing));

            GroupMembership result = service.createOrReactivate(GROUP_ID, TARGET_USER_ID, GroupRole.MEMBER, CALLER_ID);

            assertThat(result).isSameAs(existing);
            verify(membershipRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void noActiveRow_insertsNewRowAndPublishesAdded() {
            when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, TARGET_USER_ID))
                    .thenReturn(Optional.empty());

            GroupMembership result = service.createOrReactivate(GROUP_ID, TARGET_USER_ID, GroupRole.MEMBER, CALLER_ID);

            // A brand-new row is inserted (create-or-return-active) — departed rows are history and
            // are never revived; the fresh entity got the stubbed id on save.
            assertThat(result.getId()).isEqualTo(999L);
            assertThat(result.getGroupId()).isEqualTo(GROUP_ID);
            assertThat(result.getAcceptedAt()).isNotNull();
            assertThat(result.getDepartedAt()).isNull();

            ArgumentCaptor<GroupMembershipChangedEvent> eventCaptor =
                    ArgumentCaptor.forClass(GroupMembershipChangedEvent.class);
            verify(eventPublisher).publishEvent(eventCaptor.capture());
            assertThat(eventCaptor.getValue().added())
                    .containsExactly(new MembershipAdded(TARGET_USER_ID, GroupRole.MEMBER));
            // The actor is whoever invited / added, never the new member — PR 11's fan-out skips the actor.
            assertThat(eventCaptor.getValue().actorUserId()).isEqualTo(CALLER_ID);
        }

        @Test
        void facadePrimitiveBridge_delegatesToTypedCreate() {
            when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, TARGET_USER_ID))
                    .thenReturn(Optional.empty());

            service.createOrReactivate(99L, 500L, GroupRole.MEMBER, 7L);

            verify(membershipRepository).save(any(GroupMembership.class));
        }

        @Test
        void unknownGroup_throwsNotFoundBeforeMembershipLookup() {
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.createOrReactivate(GROUP_ID, TARGET_USER_ID, GroupRole.MEMBER, CALLER_ID))
                    .isInstanceOf(GroupNotFoundException.class);
            verify(membershipRepository, never()).findByGroupIdAndUserIdAndDepartedAtIsNull(any(), any());
        }
    }

    @Nested
    class RoleChanges {

        @Test
        void promote_changesRoleAndPublishesRoleChange() {
            stubActive(TARGET_USER_ID, GroupRole.MEMBER);

            GroupMembership result = service.promoteToGroupAdmin(GROUP_ID, TARGET_USER_ID, principal());

            assertThat(result.getRole()).isEqualTo(GroupRole.ADMIN);
            verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.PROMOTE));

            ArgumentCaptor<GroupMembershipChangedEvent> eventCaptor =
                    ArgumentCaptor.forClass(GroupMembershipChangedEvent.class);
            verify(eventPublisher).publishEvent(eventCaptor.capture());
            assertThat(eventCaptor.getValue().roleChanges())
                    .containsExactly(new RoleChange(TARGET_USER_ID, GroupRole.ADMIN));
            assertThat(eventCaptor.getValue().actorUserId()).isEqualTo(CALLER_ID);
        }

        @Test
        void promote_alreadyAdmin_isIdempotentNoSaveNoEvent() {
            stubActive(TARGET_USER_ID, GroupRole.ADMIN);

            GroupMembership result = service.promoteToGroupAdmin(GROUP_ID, TARGET_USER_ID, principal());

            assertThat(result.getRole()).isEqualTo(GroupRole.ADMIN);
            verify(membershipRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void demote_authFirst_deniedBeforeSoleAdminCount() {
            stubActive(TARGET_USER_ID, GroupRole.ADMIN);
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.DEMOTE));

            // Auth-first (spec §3.1): a denied caller must never reach the sole-admin count, so the
            // LastAdminError branch cannot be used to probe admin cardinality.
            assertThatThrownBy(() -> service.demoteFromGroupAdmin(GROUP_ID, TARGET_USER_ID, principal()))
                    .isInstanceOf(AccessDeniedException.class);

            verify(membershipRepository, never()).countByGroupIdAndRoleAndDepartedAtIsNull(any(), any());
            verify(membershipRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void demote_soleAdmin_throwsLastAdmin() {
            stubActive(TARGET_USER_ID, GroupRole.ADMIN);
            when(membershipRepository.countByGroupIdAndRoleAndDepartedAtIsNull(GROUP_ID, GroupRole.ADMIN))
                    .thenReturn(1L);

            assertThatThrownBy(() -> service.demoteFromGroupAdmin(GROUP_ID, TARGET_USER_ID, principal()))
                    .isInstanceOf(LastAdminException.class);
            verify(membershipRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void demote_withAnotherAdmin_demotesToMember() {
            stubActive(TARGET_USER_ID, GroupRole.ADMIN);
            when(membershipRepository.countByGroupIdAndRoleAndDepartedAtIsNull(GROUP_ID, GroupRole.ADMIN))
                    .thenReturn(2L);

            GroupMembership result = service.demoteFromGroupAdmin(GROUP_ID, TARGET_USER_ID, principal());

            assertThat(result.getRole()).isEqualTo(GroupRole.MEMBER);
        }
    }

    @Nested
    class RemoveAndLeave {

        @Test
        void removeMember_setsRemovedReasonAndPublishesRemoval() {
            stubActive(TARGET_USER_ID, GroupRole.MEMBER);

            GroupMembership result = service.removeGroupMember(GROUP_ID, TARGET_USER_ID, principal());

            assertThat(result.getDepartedAt()).isNotNull();
            assertThat(result.getDepartureReason()).isEqualTo(DepartureReason.REMOVED);
            verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.REMOVE));
            // Removing a non-admin never consults the admin count.
            verify(membershipRepository, never()).countByGroupIdAndRoleAndDepartedAtIsNull(any(), any());

            ArgumentCaptor<GroupMembershipChangedEvent> eventCaptor =
                    ArgumentCaptor.forClass(GroupMembershipChangedEvent.class);
            verify(eventPublisher).publishEvent(eventCaptor.capture());
            assertThat(eventCaptor.getValue().removedUserIds()).containsExactly(TARGET_USER_ID);
            assertThat(eventCaptor.getValue().actorUserId()).isEqualTo(CALLER_ID);
            // RSVP cleanup runs in the same transaction, before the after-commit event.
            InOrder order = inOrder(occurrenceRsvpService, eventPublisher);
            order.verify(occurrenceRsvpService).dropRsvpsForDepartedMember(GROUP_ID, TARGET_USER_ID);
            order.verify(eventPublisher).publishEvent(any(GroupMembershipChangedEvent.class));
        }

        @Test
        void removeSoleAdmin_throwsLastAdmin() {
            stubActive(TARGET_USER_ID, GroupRole.ADMIN);
            when(membershipRepository.countByGroupIdAndRoleAndDepartedAtIsNull(GROUP_ID, GroupRole.ADMIN))
                    .thenReturn(1L);

            assertThatThrownBy(() -> service.removeGroupMember(GROUP_ID, TARGET_USER_ID, principal()))
                    .isInstanceOf(LastAdminException.class);
            verify(membershipRepository, never()).save(any());
            verifyNoInteractions(eventPublisher, occurrenceRsvpService);
        }

        @Test
        void leave_setsLeftReasonAndPublishesRemoval() {
            stubActive(CALLER_ID, GroupRole.MEMBER);

            GroupMembership result = service.leaveGroup(GROUP_ID, principal());

            assertThat(result.getDepartedAt()).isNotNull();
            assertThat(result.getDepartureReason()).isEqualTo(DepartureReason.LEFT);
            verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.LEAVE));

            ArgumentCaptor<GroupMembershipChangedEvent> eventCaptor =
                    ArgumentCaptor.forClass(GroupMembershipChangedEvent.class);
            verify(eventPublisher).publishEvent(eventCaptor.capture());
            assertThat(eventCaptor.getValue().removedUserIds()).containsExactly(CALLER_ID);
            // Leaving is self-actored: the fan-out's actor rule suppresses "you were removed".
            assertThat(eventCaptor.getValue().actorUserId()).isEqualTo(CALLER_ID);
            verify(occurrenceRsvpService).dropRsvpsForDepartedMember(GROUP_ID, CALLER_ID);
        }

        @Test
        void leaveSoleAdmin_throwsLastAdmin() {
            stubActive(CALLER_ID, GroupRole.ADMIN);
            when(membershipRepository.countByGroupIdAndRoleAndDepartedAtIsNull(GROUP_ID, GroupRole.ADMIN))
                    .thenReturn(1L);

            assertThatThrownBy(() -> service.leaveGroup(GROUP_ID, principal())).isInstanceOf(LastAdminException.class);
            verify(membershipRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }
    }

    /**
     * Role data is memoised on the request principal; a write that changes the caller's own role must
     * drop that memo so the same request's field resolvers re-load the post-write roles.
     */
    @Nested
    class PrincipalMemo {

        private static final String MEMO_KEY = "memo";

        @Test
        void removeMember_self_clearsPrincipalAttributes() {
            stubActive(CALLER_ID, GroupRole.MEMBER);
            PlaygroundPrincipal principal = seededPrincipal();

            service.removeGroupMember(GROUP_ID, CALLER_ID, principal);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void promote_self_clearsPrincipalAttributes() {
            stubActive(CALLER_ID, GroupRole.MEMBER);
            PlaygroundPrincipal principal = seededPrincipal();

            service.promoteToGroupAdmin(GROUP_ID, CALLER_ID, principal);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void demote_self_clearsPrincipalAttributes() {
            stubActive(CALLER_ID, GroupRole.ADMIN);
            when(membershipRepository.countByGroupIdAndRoleAndDepartedAtIsNull(GROUP_ID, GroupRole.ADMIN))
                    .thenReturn(2L);
            PlaygroundPrincipal principal = seededPrincipal();

            service.demoteFromGroupAdmin(GROUP_ID, CALLER_ID, principal);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void removeMember_otherUser_keepsPrincipalAttributes() {
            stubActive(TARGET_USER_ID, GroupRole.MEMBER);
            PlaygroundPrincipal principal = seededPrincipal();

            service.removeGroupMember(GROUP_ID, TARGET_USER_ID, principal);

            assertThat(principal.attributes()).containsOnlyKeys(MEMO_KEY);
        }

        @Test
        void promote_otherUser_keepsPrincipalAttributes() {
            stubActive(TARGET_USER_ID, GroupRole.MEMBER);
            PlaygroundPrincipal principal = seededPrincipal();

            service.promoteToGroupAdmin(GROUP_ID, TARGET_USER_ID, principal);

            assertThat(principal.attributes()).containsOnlyKeys(MEMO_KEY);
        }

        private PlaygroundPrincipal seededPrincipal() {
            PlaygroundPrincipal principal = principal();
            principal.attributes().put(MEMO_KEY, "cached");
            return principal;
        }
    }

    @Nested
    class FindMembers {

        private final Scrollable scrollable = Scrollable.ofSize(10);
        private final Window<GroupMembership> window =
                Window.from(List.of(membership(TARGET_USER_ID, GroupRole.MEMBER)), _ -> ScrollPosition.keyset(), false);

        @Test
        void departedState_usesDepartedQuery() {
            when(membershipRepository.findByGroupIdAndDepartedAtIsNotNull(
                            GROUP_ID, scrollable.position(), scrollable.limit(), scrollable.sort()))
                    .thenReturn(window);

            Window<GroupMembership> result = service.findMembers(GROUP_ID, null, MembershipState.DEPARTED, scrollable);

            assertThat(result).isSameAs(window);
        }

        @Test
        void roleFilter_usesRoleQuery() {
            when(membershipRepository.findByGroupIdAndRoleAndDepartedAtIsNull(
                            GROUP_ID, GroupRole.ADMIN, scrollable.position(), scrollable.limit(), scrollable.sort()))
                    .thenReturn(window);

            Window<GroupMembership> result =
                    service.findMembers(GROUP_ID, GroupRole.ADMIN, MembershipState.ACTIVE, scrollable);

            assertThat(result).isSameAs(window);
        }

        @Test
        void noFilters_usesActiveQuery() {
            when(membershipRepository.findByGroupIdAndDepartedAtIsNull(
                            GROUP_ID, scrollable.position(), scrollable.limit(), scrollable.sort()))
                    .thenReturn(window);

            Window<GroupMembership> result = service.findMembers(GROUP_ID, null, MembershipState.ACTIVE, scrollable);

            assertThat(result).isSameAs(window);
        }
    }
}
