package com.wilton.playground.league.casual.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupPlayer;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.domain.GroupVisibility;
import com.wilton.playground.league.casual.repository.GroupPlayerRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.dto.CreateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.exception.GroupPlayerNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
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

    private GroupPlayerServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GroupPlayerServiceImpl(playerRepository, groupRepository, permissionContext);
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
