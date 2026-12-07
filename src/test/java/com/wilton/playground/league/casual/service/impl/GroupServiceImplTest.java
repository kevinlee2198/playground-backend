package com.wilton.playground.league.casual.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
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
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.dto.CreateGroupRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupRequest;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InvalidTimezoneException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.SlugGenerationService;
import com.wilton.playground.notification.domain.CasualGroupChatRoom;
import com.wilton.playground.notification.service.ChatRoomService;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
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

class GroupServiceImplTest {

    private static final Long CREATOR_ID = 7L;
    private static final Long GROUP_ID = 99L;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private GroupMembershipRepository membershipRepository;

    @Mock
    private GameSeriesRepository gameSeriesRepository;

    @Mock
    private InvitationRepository invitationRepository;

    @Mock
    private InviteLinkRepository inviteLinkRepository;

    @Mock
    private SlugGenerationService slugGenerationService;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private ChatRoomService chatRoomService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameLifecycleService gameLifecycleService;

    private GroupServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GroupServiceImpl(
                groupRepository,
                membershipRepository,
                gameSeriesRepository,
                invitationRepository,
                inviteLinkRepository,
                slugGenerationService,
                permissionContext,
                chatRoomService,
                eventPublisher,
                gameRepository,
                gameLifecycleService);
        when(groupRepository.save(any(Group.class))).thenAnswer(inv -> {
            Group group = inv.getArgument(0);
            if (group.getId() == null) {
                group.setId(GROUP_ID);
            }
            return group;
        });
        when(groupRepository.saveAndFlush(any(Group.class))).thenAnswer(inv -> inv.getArgument(0));
        when(membershipRepository.save(any(GroupMembership.class))).thenAnswer(inv -> inv.getArgument(0));
        when(slugGenerationService.generateSlug(any(), any(), any())).thenReturn("my-group");
        doNothing().when(permissionContext).assertAllowed(any(), any(), any());
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                CREATOR_ID,
                "user7",
                "u7@example.com",
                "First",
                "Last",
                "User 7",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private static Group group(Long id, GroupStatus status) {
        Group group = new Group();
        group.setId(id);
        group.setSlug("my-group");
        group.setName("My Group");
        group.setVisibility(GroupVisibility.UNLISTED);
        group.setStatus(status);
        group.setTimezone("America/New_York");
        group.setCreatedByUserId(CREATOR_ID);
        return group;
    }

    private void denyRead() {
        doAnswer(inv -> {
                    Supplier<? extends RuntimeException> notFound = inv.getArgument(2);
                    throw notFound.get();
                })
                .when(permissionContext)
                .requireReadable(any(), any(), any());
    }

    private static boolean isThisGroup(PermissionResource resource) {
        PermissionAttribute groupId = resource.getAttributes().get("groupId");
        return GroupServiceImpl.GROUP_RESOURCE_KIND.equals(resource.getKind())
                && GROUP_ID.toString().equals(resource.getId())
                && groupId != null
                && GROUP_ID.toString()
                        .equals(groupId.getAttributeValue().toValue().getStringValue());
    }

    private static CreateGroupRequest createRequest() {
        return new CreateGroupRequest(
                "My Group", SportType.BASKETBALL, null, null, GroupVisibility.UNLISTED, "America/New_York");
    }

    private static GroupMembership membership(Long groupId) {
        GroupMembership membership = new GroupMembership();
        membership.setGroupId(groupId);
        membership.setUserId(CREATOR_ID);
        membership.setRole(GroupRole.MEMBER);
        return membership;
    }

    @Nested
    class CreateGroup {

        @Test
        void happyPath_createsGroupChatRoomAndAdminMembership() {
            CasualGroupChatRoom chatRoom = new CasualGroupChatRoom();
            chatRoom.setId(555L);
            when(chatRoomService.createCasualGroupChatRoom(anyLong(), anyLong()))
                    .thenReturn(chatRoom);

            Group result = service.createGroup(createRequest(), principal());

            assertThat(result.getId()).isEqualTo(GROUP_ID);
            assertThat(result.getChatRoomId()).isEqualTo(555L);
            assertThat(result.getStatus()).isEqualTo(GroupStatus.ACTIVE);
            assertThat(result.getSlug()).isEqualTo("my-group");

            ArgumentCaptor<GroupMembership> membershipCaptor = ArgumentCaptor.forClass(GroupMembership.class);
            verify(membershipRepository).save(membershipCaptor.capture());
            GroupMembership membership = membershipCaptor.getValue();
            assertThat(membership.getGroupId()).isEqualTo(GROUP_ID);
            assertThat(membership.getUserId()).isEqualTo(CREATOR_ID);
            assertThat(membership.getRole()).isEqualTo(GroupRole.ADMIN);
            assertThat(membership.getAcceptedAt()).isNotNull();

            ArgumentCaptor<Object> eventCaptor = ArgumentCaptor.forClass(Object.class);
            verify(eventPublisher, times(2)).publishEvent(eventCaptor.capture());
            List<Object> events = eventCaptor.getAllValues();
            assertThat(events.get(0)).isInstanceOf(GroupCreatedEvent.class);
            GroupCreatedEvent created = (GroupCreatedEvent) events.get(0);
            assertThat(created.groupId()).isEqualTo(GROUP_ID);
            assertThat(created.chatRoomId()).isEqualTo(555L);
            assertThat(created.createdById()).isEqualTo(CREATOR_ID);
            assertThat(events.get(1)).isInstanceOf(GroupMembershipChangedEvent.class);
            GroupMembershipChangedEvent changed = (GroupMembershipChangedEvent) events.get(1);
            assertThat(changed.added())
                    .containsExactly(new GroupMembershipChangedEvent.MembershipAdded(CREATOR_ID, GroupRole.ADMIN));
            assertThat(changed.removedUserIds()).isEmpty();
            assertThat(changed.roleChanges()).isEmpty();
            assertThat(changed.actorUserId()).isEqualTo(CREATOR_ID);
        }

        @Test
        void invalidTimezone_throwsBeforeAnyWrite() {
            CreateGroupRequest request = new CreateGroupRequest("My Group", null, null, null, null, "Not/AZone");

            assertThatThrownBy(() -> service.createGroup(request, principal()))
                    .isInstanceOf(InvalidTimezoneException.class);
            verify(groupRepository, never()).save(any());
        }

        @Test
        void cerbosDenied_throwsBeforeAnyWrite() {
            doThrow(new AccessDeniedException("denied")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.createGroup(createRequest(), principal()))
                    .isInstanceOf(AccessDeniedException.class);
            verify(groupRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void slugAvailability_delegatesToGloballyUniqueExistsBySlug() {
            CasualGroupChatRoom chatRoom = new CasualGroupChatRoom();
            chatRoom.setId(555L);
            when(chatRoomService.createCasualGroupChatRoom(anyLong(), anyLong()))
                    .thenReturn(chatRoom);
            when(groupRepository.existsBySlug("taken")).thenReturn(true);
            when(groupRepository.existsBySlug("free")).thenReturn(false);

            service.createGroup(createRequest(), principal());

            ArgumentCaptor<SlugGenerationService.SlugAvailabilityChecker> checkerCaptor =
                    ArgumentCaptor.forClass(SlugGenerationService.SlugAvailabilityChecker.class);
            verify(slugGenerationService).generateSlug(any(), eq(OwnerType.GROUP), checkerCaptor.capture());
            SlugGenerationService.SlugAvailabilityChecker checker = checkerCaptor.getValue();
            assertThat(checker.isAvailable("taken")).isFalse();
            assertThat(checker.isAvailable("free")).isTrue();
        }
    }

    @Nested
    class UpdateGroup {

        @Test
        void staleExpectedVersion_throwsStaleWrite() {
            Group group = group(GROUP_ID, GroupStatus.ACTIVE);
            group.setVersion(3L);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));

            UpdateGroupRequest request = new UpdateGroupRequest(GROUP_ID, "New Name", null, null, 2L);

            assertThatThrownBy(() -> service.updateGroup(request, principal())).isInstanceOf(StaleWriteException.class);
            verify(groupRepository, never()).save(any());
        }

        @Test
        void updatesProvidedFieldsOnly() {
            Group group = group(GROUP_ID, GroupStatus.ACTIVE);
            group.setVersion(3L);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));

            UpdateGroupRequest request = new UpdateGroupRequest(GROUP_ID, "New Name", null, null, 3L);
            Group result = service.updateGroup(request, principal());

            assertThat(result.getName()).isEqualTo("New Name");
            assertThat(result.getTimezone()).isEqualTo("America/New_York");
        }

        @Test
        void unknownGroup_throwsNotFound() {
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.empty());

            UpdateGroupRequest request = new UpdateGroupRequest(GROUP_ID, "New Name", null, null, null);

            assertThatThrownBy(() -> service.updateGroup(request, principal()))
                    .isInstanceOf(GroupNotFoundException.class);
        }

        private Group stubArchivedGroup() {
            Group group = group(GROUP_ID, GroupStatus.ARCHIVED);
            group.setVersion(3L);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
            return group;
        }

        @Test
        void archived_admin_throwsGroupArchived_afterUpdate_nothingSaved() {
            Group group = stubArchivedGroup();
            UpdateGroupRequest request = new UpdateGroupRequest(GROUP_ID, "New Name", null, null, 3L);

            assertThatThrownBy(() -> service.updateGroup(request, principal()))
                    .isInstanceOf(GroupArchivedException.class)
                    .hasMessage("Group 99 is archived");

            verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            verify(groupRepository, never()).save(any());
            assertThat(group.getName()).isEqualTo("My Group");
        }

        @Test
        void archived_emptyPatch_throwsGroupArchived() {
            stubArchivedGroup();
            UpdateGroupRequest request = new UpdateGroupRequest(GROUP_ID, null, null, null, null);

            assertThatThrownBy(() -> service.updateGroup(request, principal()))
                    .isInstanceOf(GroupArchivedException.class)
                    .hasMessage("Group 99 is archived");
            verify(groupRepository, never()).save(any());
        }

        @Test
        void archived_nonAdmin_throwsAccessDenied_notArchived() {
            stubArchivedGroup();
            doThrow(new AccessDeniedException("not a group admin"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            UpdateGroupRequest request = new UpdateGroupRequest(GROUP_ID, "New Name", null, null, 3L);

            assertThatThrownBy(() -> service.updateGroup(request, principal()))
                    .isInstanceOf(AccessDeniedException.class);
            verify(groupRepository, never()).save(any());
        }

        @Test
        void unreadable_throwsNotFound_beforeRoleArchivedVersionOrTimezoneChecks() {
            stubArchivedGroup();
            denyRead();
            UpdateGroupRequest request = new UpdateGroupRequest(GROUP_ID, "New Name", null, "Mars/Olympus", 2L);

            assertThatThrownBy(() -> service.updateGroup(request, principal()))
                    .isInstanceOf(GroupNotFoundException.class)
                    .hasMessage("Group 99 not found");

            verify(permissionContext).requireReadable(any(), argThat(GroupServiceImplTest::isThisGroup), any());
            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(groupRepository, never()).save(any());
        }

        @Test
        void unreadable_emptyPatch_throwsNotFound() {
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group(GROUP_ID, GroupStatus.ACTIVE)));
            denyRead();
            UpdateGroupRequest request = new UpdateGroupRequest(GROUP_ID, null, null, null, null);

            assertThatThrownBy(() -> service.updateGroup(request, principal()))
                    .isInstanceOf(GroupNotFoundException.class)
                    .hasMessage("Group 99 not found");

            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(groupRepository, never()).save(any());
        }

        @Test
        void readableNonAdmin_isDeniedAfterTheReadCheck() {
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group(GROUP_ID, GroupStatus.ACTIVE)));
            doThrow(new AccessDeniedException("not a group admin"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            UpdateGroupRequest request = new UpdateGroupRequest(GROUP_ID, "New Name", null, null, null);

            assertThatThrownBy(() -> service.updateGroup(request, principal()))
                    .isInstanceOf(AccessDeniedException.class);

            InOrder order = inOrder(permissionContext);
            order.verify(permissionContext).requireReadable(any(), any(), any());
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
            verify(groupRepository, never()).save(any());
        }

        @Test
        void archived_withStaleVersionAndBadTimezone_throwsGroupArchived() {
            stubArchivedGroup();
            UpdateGroupRequest request = new UpdateGroupRequest(GROUP_ID, null, null, "Mars/Olympus", 2L);

            assertThatThrownBy(() -> service.updateGroup(request, principal()))
                    .isInstanceOf(GroupArchivedException.class)
                    .hasMessage("Group 99 is archived");
            verify(groupRepository, never()).save(any());
        }
    }

    @Nested
    class ArchiveGroup {

        @Test
        void cascadesActiveSeriesToEndedAndPublishesIds() {
            Group group = group(GROUP_ID, GroupStatus.ACTIVE);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
            GameSeries seriesA = new GameSeries();
            seriesA.setId(11L);
            seriesA.setStatus(GameSeriesStatus.ACTIVE);
            GameSeries seriesB = new GameSeries();
            seriesB.setId(12L);
            seriesB.setStatus(GameSeriesStatus.ACTIVE);
            when(gameSeriesRepository.findByGroupIdAndStatusOrderByIdAsc(GROUP_ID, GameSeriesStatus.ACTIVE))
                    .thenReturn(List.of(seriesA, seriesB));

            Group result = service.archiveGroup(GROUP_ID, principal());

            assertThat(result.getStatus()).isEqualTo(GroupStatus.ARCHIVED);
            assertThat(seriesA.getStatus()).isEqualTo(GameSeriesStatus.ENDED);
            assertThat(seriesB.getStatus()).isEqualTo(GameSeriesStatus.ENDED);
            verify(gameSeriesRepository).saveAll(List.of(seriesA, seriesB));

            ArgumentCaptor<GroupArchivedEvent> eventCaptor = ArgumentCaptor.forClass(GroupArchivedEvent.class);
            verify(eventPublisher).publishEvent(eventCaptor.capture());
            assertThat(eventCaptor.getValue().groupId()).isEqualTo(GROUP_ID);
            assertThat(eventCaptor.getValue().cascadedSeriesIds()).containsExactly(11L, 12L);
        }

        @Test
        void alreadyArchived_isIdempotentNoCascadeNoEvent() {
            Group group = group(GROUP_ID, GroupStatus.ARCHIVED);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));

            Group result = service.archiveGroup(GROUP_ID, principal());

            assertThat(result.getStatus()).isEqualTo(GroupStatus.ARCHIVED);
            verify(gameSeriesRepository, never()).findByGroupIdAndStatus(any(), any());
            verify(gameSeriesRepository, never()).findByGroupIdAndStatusOrderByIdAsc(any(), any());
            verifyNoInteractions(gameRepository, gameLifecycleService);
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void unreadable_throwsNotFound_beforeRoleOrArchivedChecks_nothingTouched() {
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group(GROUP_ID, GroupStatus.ARCHIVED)));
            denyRead();

            assertThatThrownBy(() -> service.archiveGroup(GROUP_ID, principal()))
                    .isInstanceOf(GroupNotFoundException.class)
                    .hasMessage("Group 99 not found");

            verify(permissionContext).requireReadable(any(), argThat(GroupServiceImplTest::isThisGroup), any());
            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(groupRepository, never()).saveAndFlush(any());
            verifyNoInteractions(
                    gameSeriesRepository,
                    invitationRepository,
                    inviteLinkRepository,
                    gameRepository,
                    gameLifecycleService,
                    eventPublisher);
        }

        @Test
        void readableNonAdmin_isDeniedAfterTheReadCheck() {
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group(GROUP_ID, GroupStatus.ACTIVE)));
            doThrow(new AccessDeniedException("not a group admin"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.ARCHIVE));

            assertThatThrownBy(() -> service.archiveGroup(GROUP_ID, principal()))
                    .isInstanceOf(AccessDeniedException.class);

            InOrder order = inOrder(permissionContext);
            order.verify(permissionContext).requireReadable(any(), any(), any());
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.ARCHIVE));
            verify(groupRepository, never()).saveAndFlush(any());
        }

        @Test
        void archive_locksSeriesInIdOrder_thenCancelsUpcomingGames() {
            Group group = group(GROUP_ID, GroupStatus.ACTIVE);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
            List<Long> upcoming = List.of(31L, 32L);
            when(gameRepository.findIdsByGroupIdAndGameStatusAndStartDateAfter(
                            eq(GROUP_ID), eq(GameStatus.SCHEDULED), any()))
                    .thenReturn(upcoming);

            service.archiveGroup(GROUP_ID, principal());

            ArgumentCaptor<Instant> now = ArgumentCaptor.forClass(Instant.class);
            InOrder order = inOrder(
                    groupRepository,
                    gameSeriesRepository,
                    invitationRepository,
                    inviteLinkRepository,
                    gameRepository,
                    gameLifecycleService);
            order.verify(groupRepository).saveAndFlush(group);
            order.verify(gameSeriesRepository).findByGroupIdAndStatusOrderByIdAsc(GROUP_ID, GameSeriesStatus.ACTIVE);
            order.verify(invitationRepository)
                    .revokePendingForOwner(
                            eq(OwnerType.GROUP),
                            eq(GROUP_ID),
                            eq(InvitationStatus.SENT),
                            eq(InvitationStatus.REVOKED),
                            now.capture(),
                            eq(CREATOR_ID));
            order.verify(inviteLinkRepository)
                    .revokeActiveForOwner(eq(OwnerType.GROUP), eq(GROUP_ID), now.capture(), eq(CREATOR_ID));
            order.verify(gameRepository)
                    .findIdsByGroupIdAndGameStatusAndStartDateAfter(
                            eq(GROUP_ID), eq(GameStatus.SCHEDULED), now.capture());
            order.verify(gameLifecycleService).cancelForOwnerArchive(eq(upcoming), now.capture(), eq(CREATOR_ID));
            assertThat(now.getAllValues()).hasSize(4).containsOnly(now.getValue());
            verify(gameSeriesRepository, never()).findByGroupIdAndStatus(any(), any());
        }
    }

    @Nested
    class ArchiveRevokes {

        @Test
        void archive_flushesOwnerBeforeRevokes_withOneInstant() {
            Group group = group(GROUP_ID, GroupStatus.ACTIVE);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
            when(gameSeriesRepository.findByGroupIdAndStatusOrderByIdAsc(GROUP_ID, GameSeriesStatus.ACTIVE))
                    .thenReturn(List.of());
            Instant before = Instant.now();

            Group result = service.archiveGroup(GROUP_ID, principal());

            assertThat(result.getStatus()).isEqualTo(GroupStatus.ARCHIVED);
            ArgumentCaptor<Instant> now = ArgumentCaptor.forClass(Instant.class);
            InOrder order = inOrder(
                    groupRepository, gameSeriesRepository, invitationRepository, inviteLinkRepository, eventPublisher);
            order.verify(groupRepository).saveAndFlush(group);
            order.verify(gameSeriesRepository).saveAll(any());
            order.verify(invitationRepository)
                    .revokePendingForOwner(
                            eq(OwnerType.GROUP),
                            eq(GROUP_ID),
                            eq(InvitationStatus.SENT),
                            eq(InvitationStatus.REVOKED),
                            now.capture(),
                            eq(CREATOR_ID));
            order.verify(inviteLinkRepository)
                    .revokeActiveForOwner(eq(OwnerType.GROUP), eq(GROUP_ID), now.capture(), eq(CREATOR_ID));
            order.verify(eventPublisher).publishEvent(any(GroupArchivedEvent.class));
            assertThat(now.getAllValues()).hasSize(2);
            assertThat(now.getAllValues().get(1)).isEqualTo(now.getAllValues().get(0));
            assertThat(now.getValue()).isAfterOrEqualTo(before);
            verify(groupRepository, never()).save(any());
        }

        @Test
        void archive_alreadyArchived_revokesNothing() {
            Group group = group(GROUP_ID, GroupStatus.ARCHIVED);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));

            Group result = service.archiveGroup(GROUP_ID, principal());

            assertThat(result.getStatus()).isEqualTo(GroupStatus.ARCHIVED);
            verifyNoInteractions(invitationRepository, inviteLinkRepository);
            verify(groupRepository, never()).saveAndFlush(any());
            verify(eventPublisher, never()).publishEvent(any());
        }
    }

    @Nested
    class ResolveByIdOrSlug {

        @Test
        void memberAllowedByCerbos_returnsGroup() {
            Group group = group(GROUP_ID, GroupStatus.ACTIVE);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(true);

            assertThat(service.resolveByIdOrSlug("99", principal())).contains(group);
        }

        @Test
        void nonMemberDeniedByCerbos_returnsEmpty() {
            Group group = group(GROUP_ID, GroupStatus.ACTIVE);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(false);

            assertThat(service.resolveByIdOrSlug("99", principal())).isEmpty();
        }

        @Test
        void nullPrincipal_returnsEmptyWithoutCerbosCall() {
            Group group = group(GROUP_ID, GroupStatus.ACTIVE);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));

            assertThat(service.resolveByIdOrSlug("99", null)).isEmpty();
            verify(permissionContext, never()).isAllowed(any(), any(), any());
        }

        @Test
        void fallsBackToGlobalSlugLookup() {
            Group group = group(GROUP_ID, GroupStatus.ACTIVE);
            when(groupRepository.findBySlug("my-group")).thenReturn(Optional.of(group));
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(true);

            assertThat(service.resolveByIdOrSlug("my-group", principal())).contains(group);
        }
    }

    @Nested
    class FindMyGroups {

        @Test
        void noRoleFilter_returnsGroupsForActiveMembershipsNewestFirst() {
            when(membershipRepository.findByUserIdAndDepartedAtIsNull(CREATOR_ID))
                    .thenReturn(List.of(membership(1L), membership(2L)));
            Group older = group(1L, GroupStatus.ACTIVE);
            Group newer = group(2L, GroupStatus.ACTIVE);
            when(groupRepository.findByIdIn(List.of(1L, 2L))).thenReturn(List.of(older, newer));

            Window<Group> result = service.findMyGroups(principal(), null, Scrollable.ofSize(10));

            assertThat(result.getContent()).containsExactly(newer, older);
        }

        @Test
        void roleFilter_usesWindowedMembershipQuery() {
            Window<GroupMembership> membershipWindow =
                    Window.from(List.of(membership(5L)), _ -> ScrollPosition.keyset(), false);
            when(membershipRepository.findByUserIdAndRoleAndDepartedAtIsNull(
                            eq(CREATOR_ID), eq(GroupRole.ADMIN), any(), any(), any()))
                    .thenReturn(membershipWindow);
            Group adminGroup = group(5L, GroupStatus.ACTIVE);
            when(groupRepository.findByIdIn(List.of(5L))).thenReturn(List.of(adminGroup));

            Window<Group> result = service.findMyGroups(principal(), GroupRole.ADMIN, Scrollable.ofSize(10));

            assertThat(result.getContent()).containsExactly(adminGroup);
            verify(membershipRepository, never()).findByUserIdAndDepartedAtIsNull(CREATOR_ID);
        }

        @Test
        void noMemberships_returnsEmptyWindow() {
            when(membershipRepository.findByUserIdAndDepartedAtIsNull(CREATOR_ID))
                    .thenReturn(List.of());

            Window<Group> result = service.findMyGroups(principal(), null, Scrollable.ofSize(10));

            assertThat(result.getContent()).isEmpty();
            verify(groupRepository, never()).findByIdIn(any());
        }
    }

    @Nested
    class GetChatRoomId {

        @Test
        void returnsChatRoomIdForExistingGroup() {
            Group group = group(GROUP_ID, GroupStatus.ACTIVE);
            group.setChatRoomId(555L);
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));

            assertThat(service.getChatRoomId(GROUP_ID)).isEqualTo(555L);
        }

        @Test
        void returnsNullWhenGroupMissing() {
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.empty());

            assertThat(service.getChatRoomId(GROUP_ID)).isNull();
        }
    }

    @Nested
    class FindGamesForGroup {

        private final Scrollable scrollable = Scrollable.ofSize(10);

        @Test
        void member_getsGroupGames_filteredByStatusWhenGiven() {
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                    .thenReturn(true);
            Window<Game> window = Window.from(List.of(new Game()), _ -> ScrollPosition.keyset(), false);
            when(gameRepository.findByGroupIdAndGameStatus(
                            GROUP_ID,
                            GameStatus.SCHEDULED,
                            scrollable.position(),
                            scrollable.limit(),
                            scrollable.sort()))
                    .thenReturn(window);

            assertThat(service.findGamesForGroup(GROUP_ID, GameStatus.SCHEDULED, scrollable, principal()))
                    .isSameAs(window);
        }

        @Test
        void nonMember_getsEmptyWindowWithoutQuerying() {
            when(permissionContext.isAllowed(any(), any(), any())).thenReturn(false);

            assertThat(service.findGamesForGroup(GROUP_ID, null, scrollable, principal()))
                    .isEmpty();
            verify(gameRepository, never()).findByGroupId(any(), any(), any(), any());
        }
    }

    @Nested
    class FindReadableByIds {

        @Test
        void keepsOnlyGroupsTheCallerMayRead() {
            Group readable = group(GROUP_ID, GroupStatus.ACTIVE);
            Group hidden = group(500L, GroupStatus.ACTIVE);
            when(groupRepository.findByIdIn(Set.of(GROUP_ID, 500L))).thenReturn(List.of(readable, hidden));
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                    .thenAnswer(inv -> GROUP_ID.toString().equals(((PermissionResource) inv.getArgument(1)).getId()));

            assertThat(service.findReadableByIds(Set.of(GROUP_ID, 500L), principal()))
                    .containsOnlyKeys(GROUP_ID);
        }

        @Test
        void emptyInput_returnsEmpty() {
            assertThat(service.findReadableByIds(Set.of(), principal())).isEmpty();
        }
    }
}
