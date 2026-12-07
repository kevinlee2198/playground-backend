package com.wilton.playground.league.casual.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupPlayer;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.domain.GroupVisibility;
import com.wilton.playground.league.casual.repository.GroupPlayerRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.dto.CreateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.GroupPlayerNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class GroupPlayerServiceImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long GROUP_ID = 99L;
    private static final Long PLAYER_ID = 400L;
    private static final Long REAL_USER_ID = 500L;

    @Mock
    private GroupPlayerRepository playerRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    private GroupPlayerServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GroupPlayerServiceImpl(playerRepository, groupRepository, permissionContext, ownerArchiveGate);
        when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group()));
        when(playerRepository.save(any(GroupPlayer.class))).thenAnswer(inv -> {
            GroupPlayer p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(PLAYER_ID);
            }
            return p;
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

    private static GroupPlayer placeholder() {
        GroupPlayer player = new GroupPlayer();
        player.setId(PLAYER_ID);
        player.setGroupId(GROUP_ID);
        player.setUserId(null);
        player.setDisplayName("Ringer");
        player.setStatus(PlayerStatus.ACTIVE);
        return player;
    }

    private static GroupPlayer realUserPlayer() {
        GroupPlayer player = placeholder();
        player.setUserId(REAL_USER_ID);
        return player;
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

    private void stubPlayer(GroupPlayer player) {
        when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.of(player));
    }

    @Nested
    class CreatePlaceholderPlayer {

        @Test
        void happyPath_createsActivePlaceholderWithNullUserId() {
            GroupPlayer result = service.createPlaceholderPlayer(
                    new CreateGroupPlaceholderPlayerRequest(GROUP_ID, "Ringer"), principal());

            assertThat(result.getGroupId()).isEqualTo(GROUP_ID);
            assertThat(result.getUserId()).isNull();
            assertThat(result.getDisplayName()).isEqualTo("Ringer");
            assertThat(result.getStatus()).isEqualTo(PlayerStatus.ACTIVE);
        }

        @Test
        void cerbosDenial_mapsToInsufficientGroupRoleAndSkipsWrite() {
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.createPlaceholderPlayer(
                            new CreateGroupPlaceholderPlayerRequest(GROUP_ID, "Ringer"), principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);
            verify(playerRepository, never()).save(any());
        }
    }

    @Nested
    class UpdatePlaceholderPlayer {

        @Test
        void onRealUserPlayer_throwsIllegalArgument() {
            stubPlayer(realUserPlayer());

            assertThatThrownBy(() -> service.updatePlaceholderPlayer(
                            new UpdateGroupPlaceholderPlayerRequest(PLAYER_ID, "New Name"), principal()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("backed by a real user");
            verify(playerRepository, never()).save(any());
        }

        @Test
        void onPlaceholder_updatesDisplayName() {
            stubPlayer(placeholder());

            GroupPlayer result = service.updatePlaceholderPlayer(
                    new UpdateGroupPlaceholderPlayerRequest(PLAYER_ID, "New Name"), principal());

            assertThat(result.getDisplayName()).isEqualTo("New Name");
        }

        @Test
        void unknownPlayer_throwsNotFound() {
            when(playerRepository.findById(PLAYER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updatePlaceholderPlayer(
                            new UpdateGroupPlaceholderPlayerRequest(PLAYER_ID, "New Name"), principal()))
                    .isInstanceOf(GroupPlayerNotFoundException.class);
        }
    }

    @Nested
    class DeletePlaceholderPlayer {

        @Test
        void onRealUserPlayer_throwsIllegalArgument() {
            stubPlayer(realUserPlayer());

            assertThatThrownBy(() -> service.deletePlaceholderPlayer(PLAYER_ID, principal()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("use removeGroupPlayer instead");
            verify(playerRepository, never()).delete(any(GroupPlayer.class));
        }

        @Test
        void onPlaceholder_hardDeletes() {
            GroupPlayer player = placeholder();
            stubPlayer(player);

            service.deletePlaceholderPlayer(PLAYER_ID, principal());

            verify(playerRepository).delete(player);
        }
    }

    @Nested
    class RemoveGroupPlayer {

        @Test
        void activePlayer_isSoftRemoved() {
            stubPlayer(realUserPlayer());

            GroupPlayer result = service.removeGroupPlayer(PLAYER_ID, principal());

            assertThat(result.getStatus()).isEqualTo(PlayerStatus.REMOVED);
            verify(playerRepository).save(any(GroupPlayer.class));
        }

        @Test
        void alreadyRemoved_isIdempotentNoSave() {
            GroupPlayer player = realUserPlayer();
            player.setStatus(PlayerStatus.REMOVED);
            stubPlayer(player);

            GroupPlayer result = service.removeGroupPlayer(PLAYER_ID, principal());

            assertThat(result.getStatus()).isEqualTo(PlayerStatus.REMOVED);
            verify(playerRepository, never()).save(any());
        }
    }

    @Nested
    class ArchivedGroup {

        @Test
        void createPlaceholderPlayer_archived_admin_throwsGroupArchived_nothingSaved() {
            stubArchivedGroup();

            assertThatThrownBy(() -> service.createPlaceholderPlayer(createRequest(), principal()))
                    .isInstanceOfSatisfying(
                            GroupArchivedException.class,
                            e -> assertThat(e.getGroupId()).isEqualTo(GROUP_ID));

            verifyRoleThenGate(PlaygroundResourceAction.CREATE);
            verify(playerRepository, never()).save(any());
        }

        @Test
        void createPlaceholderPlayer_archived_nonAdmin_throwsInsufficientGroupRole_gateNeverCalled() {
            stubArchivedGroup();
            denyRole();

            assertThatThrownBy(() -> service.createPlaceholderPlayer(createRequest(), principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);

            verifyNoInteractions(ownerArchiveGate);
            verify(playerRepository, never()).save(any());
        }

        @Test
        void updatePlaceholderPlayer_archived_realUserPlayer_throwsGroupArchived_notIllegalArgument() {
            stubPlayer(realUserPlayer());
            stubArchivedGroup();

            assertThatThrownBy(() -> service.updatePlaceholderPlayer(renameRequest(), principal()))
                    .isInstanceOfSatisfying(
                            GroupArchivedException.class,
                            e -> assertThat(e.getGroupId()).isEqualTo(GROUP_ID));

            verifyRoleThenGate(PlaygroundResourceAction.UPDATE);
            verify(playerRepository, never()).save(any());
        }

        @Test
        void updatePlaceholderPlayer_archived_nonAdmin_throwsInsufficientGroupRole_gateNeverCalled() {
            GroupPlayer existing = placeholder();
            stubPlayer(existing);
            stubArchivedGroup();
            denyRole();

            assertThatThrownBy(() -> service.updatePlaceholderPlayer(renameRequest(), principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);

            verifyNoInteractions(ownerArchiveGate);
            assertThat(existing.getDisplayName()).isEqualTo("Ringer");
            verify(playerRepository, never()).save(any());
        }

        @Test
        void deletePlaceholderPlayer_archived_admin_throwsGroupArchived_nothingDeleted() {
            stubPlayer(placeholder());
            stubArchivedGroup();

            assertThatThrownBy(() -> service.deletePlaceholderPlayer(PLAYER_ID, principal()))
                    .isInstanceOfSatisfying(
                            GroupArchivedException.class,
                            e -> assertThat(e.getGroupId()).isEqualTo(GROUP_ID));

            verifyRoleThenGate(PlaygroundResourceAction.DELETE);
            verify(playerRepository, never()).delete(any(GroupPlayer.class));
        }

        @Test
        void deletePlaceholderPlayer_archived_realUserPlayer_throwsGroupArchived_notIllegalArgument() {
            stubPlayer(realUserPlayer());
            stubArchivedGroup();

            assertThatThrownBy(() -> service.deletePlaceholderPlayer(PLAYER_ID, principal()))
                    .isInstanceOfSatisfying(
                            GroupArchivedException.class,
                            e -> assertThat(e.getGroupId()).isEqualTo(GROUP_ID));

            verifyRoleThenGate(PlaygroundResourceAction.DELETE);
            verify(playerRepository, never()).delete(any(GroupPlayer.class));
        }

        @Test
        void deletePlaceholderPlayer_archived_nonAdmin_throwsInsufficientGroupRole_gateNeverCalled() {
            stubPlayer(placeholder());
            stubArchivedGroup();
            denyRole();

            assertThatThrownBy(() -> service.deletePlaceholderPlayer(PLAYER_ID, principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);

            verifyNoInteractions(ownerArchiveGate);
            verify(playerRepository, never()).delete(any(GroupPlayer.class));
        }

        @Test
        void removeGroupPlayer_archived_alreadyRemoved_throwsGroupArchived_notNoOp() {
            GroupPlayer already = realUserPlayer();
            already.setStatus(PlayerStatus.REMOVED);
            stubPlayer(already);
            stubArchivedGroup();

            assertThatThrownBy(() -> service.removeGroupPlayer(PLAYER_ID, principal()))
                    .isInstanceOfSatisfying(
                            GroupArchivedException.class,
                            e -> assertThat(e.getGroupId()).isEqualTo(GROUP_ID));

            verifyRoleThenGate(PlaygroundResourceAction.REMOVE);
            verify(playerRepository, never()).save(any());
        }

        @Test
        void removeGroupPlayer_archived_nonAdmin_throwsInsufficientGroupRole_gateNeverCalled() {
            GroupPlayer active = realUserPlayer();
            stubPlayer(active);
            stubArchivedGroup();
            denyRole();

            assertThatThrownBy(() -> service.removeGroupPlayer(PLAYER_ID, principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);

            verifyNoInteractions(ownerArchiveGate);
            assertThat(active.getStatus()).isEqualTo(PlayerStatus.ACTIVE);
            verify(playerRepository, never()).save(any());
        }

        private void stubArchivedGroup() {
            doThrow(new GroupArchivedException(GROUP_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.GROUP, GROUP_ID);
        }

        private void denyRole() {
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());
        }

        private void verifyRoleThenGate(PlaygroundResourceAction action) {
            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(action));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, GROUP_ID);
        }

        private static CreateGroupPlaceholderPlayerRequest createRequest() {
            return new CreateGroupPlaceholderPlayerRequest(GROUP_ID, "Ringer");
        }

        private static UpdateGroupPlaceholderPlayerRequest renameRequest() {
            return new UpdateGroupPlaceholderPlayerRequest(PLAYER_ID, "New Name");
        }
    }

    @Nested
    class GroupReadCheck {

        private final Map<String, PermissionAttribute> groupAttributes =
                Map.of("groupId", PermissionAttribute.stringValue(GROUP_ID.toString()));

        @BeforeEach
        void stubGroupAttributes() {
            when(permissionContext.ownerAttributes(OwnerType.GROUP, GROUP_ID)).thenReturn(groupAttributes);
        }

        @Test
        void createPlaceholderPlayer_unreadable_throwsGroupNotFound_beforeRoleGateAndWrite() {
            denyRead();

            assertThatThrownBy(() -> service.createPlaceholderPlayer(
                            new CreateGroupPlaceholderPlayerRequest(GROUP_ID, "Ringer"), principal()))
                    .isInstanceOf(GroupNotFoundException.class)
                    .hasMessage("Group " + GROUP_ID + " not found");

            verifyStoppedAtGroupRead();
            verify(playerRepository, never()).save(any());
        }

        @Test
        void updatePlaceholderPlayer_unreadable_realUserPlayer_throwsPlayerNotFound_beforeRoleGateAndWrite() {
            stubPlayer(realUserPlayer());
            denyRead();

            assertThatThrownBy(() -> service.updatePlaceholderPlayer(
                            new UpdateGroupPlaceholderPlayerRequest(PLAYER_ID, "New Name"), principal()))
                    .isInstanceOf(GroupPlayerNotFoundException.class)
                    .hasMessage("GroupPlayer " + PLAYER_ID + " not found");

            verifyStoppedAtPlayerRead();
            verify(playerRepository, never()).save(any());
        }

        @Test
        void updatePlaceholderPlayer_unreadable_withoutDisplayName_throwsPlayerNotFound_beforeRoleGateAndWrite() {
            stubPlayer(placeholder());
            denyRead();

            assertThatThrownBy(() -> service.updatePlaceholderPlayer(
                            new UpdateGroupPlaceholderPlayerRequest(PLAYER_ID, null), principal()))
                    .isInstanceOf(GroupPlayerNotFoundException.class)
                    .hasMessage("GroupPlayer " + PLAYER_ID + " not found");

            verifyStoppedAtPlayerRead();
            verify(playerRepository, never()).save(any());
        }

        @Test
        void deletePlaceholderPlayer_unreadable_realUserPlayer_throwsPlayerNotFound_beforeRoleGateAndWrite() {
            stubPlayer(realUserPlayer());
            denyRead();

            assertThatThrownBy(() -> service.deletePlaceholderPlayer(PLAYER_ID, principal()))
                    .isInstanceOf(GroupPlayerNotFoundException.class)
                    .hasMessage("GroupPlayer " + PLAYER_ID + " not found");

            verifyStoppedAtPlayerRead();
            verify(playerRepository, never()).delete(any(GroupPlayer.class));
        }

        @Test
        void removeGroupPlayer_unreadable_alreadyRemoved_throwsPlayerNotFound_beforeRoleGateAndEarlyReturn() {
            GroupPlayer already = realUserPlayer();
            already.setStatus(PlayerStatus.REMOVED);
            stubPlayer(already);
            denyRead();

            assertThatThrownBy(() -> service.removeGroupPlayer(PLAYER_ID, principal()))
                    .isInstanceOf(GroupPlayerNotFoundException.class)
                    .hasMessage("GroupPlayer " + PLAYER_ID + " not found");

            verifyStoppedAtPlayerRead();
            verify(playerRepository, never()).save(any());
        }

        @Test
        void createPlaceholderPlayer_readableWithoutRole_throwsInsufficientGroupRole_afterRead() {
            denyRole();

            assertThatThrownBy(() -> service.createPlaceholderPlayer(
                            new CreateGroupPlaceholderPlayerRequest(GROUP_ID, "Ringer"), principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);

            verifyReadThenRole(PlaygroundResourceAction.CREATE);
        }

        @Test
        void updatePlaceholderPlayer_readableWithoutRole_throwsInsufficientGroupRole_afterRead() {
            stubPlayer(placeholder());
            denyRole();

            assertThatThrownBy(() -> service.updatePlaceholderPlayer(
                            new UpdateGroupPlaceholderPlayerRequest(PLAYER_ID, "New Name"), principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);

            verifyReadThenRole(PlaygroundResourceAction.UPDATE);
        }

        @Test
        void deletePlaceholderPlayer_readableWithoutRole_throwsInsufficientGroupRole_afterRead() {
            stubPlayer(placeholder());
            denyRole();

            assertThatThrownBy(() -> service.deletePlaceholderPlayer(PLAYER_ID, principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);

            verifyReadThenRole(PlaygroundResourceAction.DELETE);
        }

        @Test
        void removeGroupPlayer_readableWithoutRole_throwsInsufficientGroupRole_afterRead() {
            stubPlayer(realUserPlayer());
            denyRole();

            assertThatThrownBy(() -> service.removeGroupPlayer(PLAYER_ID, principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);

            verifyReadThenRole(PlaygroundResourceAction.REMOVE);
        }

        private void denyRead() {
            doAnswer(invocation -> {
                        Supplier<? extends RuntimeException> notFound = invocation.getArgument(2);
                        throw notFound.get();
                    })
                    .when(permissionContext)
                    .requireReadable(any(), any(), any());
        }

        private void denyRole() {
            doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());
        }

        private void verifyStoppedAtGroupRead() {
            PermissionResource resource = stoppedAtRead();
            assertThat(resource.getKind()).isEqualTo(ResourceKinds.GROUP);
            assertThat(resource.getId()).isEqualTo(GROUP_ID.toString());
            assertThat(resource.getAttributes()).isEqualTo(groupAttributes);
        }

        private void verifyStoppedAtPlayerRead() {
            PermissionResource resource = stoppedAtRead();
            assertThat(resource.getKind()).isEqualTo(ResourceKinds.GROUP_PLAYER);
            assertThat(resource.getId()).isEqualTo(PLAYER_ID.toString()).isNotEqualTo(GROUP_ID.toString());
            assertThat(resource.getAttributes()).containsOnlyKeys("groupId");
            assertThat(resource.getAttributes()
                            .get("groupId")
                            .getAttributeValue()
                            .toValue()
                            .getStringValue())
                    .isEqualTo(GROUP_ID.toString());
        }

        private PermissionResource stoppedAtRead() {
            ArgumentCaptor<PermissionResource> resource = ArgumentCaptor.forClass(PermissionResource.class);
            verify(permissionContext).requireReadable(any(), resource.capture(), any());
            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verifyNoInteractions(ownerArchiveGate);
            return resource.getValue();
        }

        private void verifyReadThenRole(PlaygroundResourceAction action) {
            InOrder order = inOrder(permissionContext);
            order.verify(permissionContext).requireReadable(any(), any(), any());
            order.verify(permissionContext).assertAllowed(any(), any(), eq(action));
            verifyNoInteractions(ownerArchiveGate);
        }
    }

    @Nested
    class FindPlayers {

        private final Scrollable scrollable = Scrollable.ofSize(10);
        private final Window<GroupPlayer> window =
                Window.from(List.of(placeholder()), _ -> ScrollPosition.keyset(), false);

        @Test
        void statusFilter_usesStatusQuery() {
            when(playerRepository.findByGroupIdAndStatus(
                            GROUP_ID,
                            PlayerStatus.ACTIVE,
                            scrollable.position(),
                            scrollable.limit(),
                            scrollable.sort()))
                    .thenReturn(window);

            Window<GroupPlayer> result = service.findPlayers(GROUP_ID, PlayerStatus.ACTIVE, scrollable);

            assertThat(result).isSameAs(window);
        }

        @Test
        void noStatus_usesGroupQuery() {
            when(playerRepository.findByGroupId(GROUP_ID, scrollable.position(), scrollable.limit(), scrollable.sort()))
                    .thenReturn(window);

            Window<GroupPlayer> result = service.findPlayers(GROUP_ID, null, scrollable);

            assertThat(result).isSameAs(window);
        }
    }
}
