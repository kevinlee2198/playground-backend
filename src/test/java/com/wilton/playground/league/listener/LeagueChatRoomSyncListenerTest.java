package com.wilton.playground.league.listener;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.event.GroupArchivedEvent;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.event.LeagueArchivedEvent;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.shared.api.GroupChatRoomLookup;
import com.wilton.playground.league.shared.api.LeagueChatRoomLookup;
import com.wilton.playground.notification.service.ChatRoomService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/** The event is only the trigger: every touched user's chat row mirrors their current membership. */
class LeagueChatRoomSyncListenerTest {

    private static final Long LEAGUE_ID = 10L;
    private static final Long GROUP_ID = 11L;
    private static final Long CHAT_ROOM_ID = 77L;
    private static final Long ACTOR_ID = 1L;
    private static final Long USER_ID = 42L;

    @Mock
    private LeagueChatRoomLookup leagueChatRoomLookup;

    @Mock
    private GroupChatRoomLookup groupChatRoomLookup;

    @Mock
    private LeagueMembershipRepository leagueMembershipRepository;

    @Mock
    private GroupMembershipRepository groupMembershipRepository;

    @Mock
    private ChatRoomService chatRoomService;

    private LeagueChatRoomSyncListener listener;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new LeagueChatRoomSyncListener(
                leagueChatRoomLookup,
                groupChatRoomLookup,
                leagueMembershipRepository,
                groupMembershipRepository,
                chatRoomService);
    }

    @Nested
    class League {

        @BeforeEach
        void chatRoomExists() {
            when(leagueChatRoomLookup.getChatRoomId(LEAGUE_ID)).thenReturn(CHAT_ROOM_ID);
        }

        @Test
        void added_activeMember_syncsAsMember() {
            stubLeagueMembership(USER_ID, LeagueRole.MEMBER);

            listener.on(leagueEvent(List.of(added(USER_ID, LeagueRole.MEMBER)), List.of(), List.of()));

            verify(chatRoomService).syncMember(CHAT_ROOM_ID, USER_ID, ChatRoomRole.MEMBER);
            verifyNoMoreInteractions(chatRoomService);
        }

        @Test
        void added_activeAdmin_syncsAsAdmin() {
            stubLeagueMembership(USER_ID, LeagueRole.ADMIN);

            listener.on(leagueEvent(List.of(added(USER_ID, LeagueRole.ADMIN)), List.of(), List.of()));

            verify(chatRoomService).syncMember(CHAT_ROOM_ID, USER_ID, ChatRoomRole.ADMIN);
        }

        @Test
        void added_butMembershipAlreadyDeparted_removesFromRoom() {
            when(leagueMembershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, USER_ID))
                    .thenReturn(Optional.empty());

            listener.on(leagueEvent(List.of(added(USER_ID, LeagueRole.MEMBER)), List.of(), List.of()));

            verify(chatRoomService).removeSyncedMember(CHAT_ROOM_ID, USER_ID);
            verifyNoMoreInteractions(chatRoomService);
        }

        @Test
        void removed_noActiveMembership_removesFromRoom() {
            when(leagueMembershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, USER_ID))
                    .thenReturn(Optional.empty());

            listener.on(leagueEvent(List.of(), List.of(USER_ID), List.of()));

            verify(chatRoomService).removeSyncedMember(CHAT_ROOM_ID, USER_ID);
            verifyNoMoreInteractions(chatRoomService);
        }

        @Test
        void removed_butReAddedSince_syncsCurrentMembership() {
            stubLeagueMembership(USER_ID, LeagueRole.MEMBER);

            listener.on(leagueEvent(List.of(), List.of(USER_ID), List.of()));

            verify(chatRoomService).syncMember(CHAT_ROOM_ID, USER_ID, ChatRoomRole.MEMBER);
            verifyNoMoreInteractions(chatRoomService);
        }

        @Test
        void roleChange_syncsRoleFromDatabaseNotEvent() {
            stubLeagueMembership(USER_ID, LeagueRole.MEMBER);

            listener.on(leagueEvent(
                    List.of(),
                    List.of(),
                    List.of(new LeagueMembershipChangedEvent.RoleChange(USER_ID, LeagueRole.ADMIN))));

            verify(chatRoomService).syncMember(CHAT_ROOM_ID, USER_ID, ChatRoomRole.MEMBER);
            verifyNoMoreInteractions(chatRoomService);
        }

        @Test
        void sameUserInSeveralLists_syncedOnce() {
            stubLeagueMembership(USER_ID, LeagueRole.ADMIN);

            listener.on(leagueEvent(
                    List.of(added(USER_ID, LeagueRole.MEMBER)),
                    List.of(),
                    List.of(new LeagueMembershipChangedEvent.RoleChange(USER_ID, LeagueRole.ADMIN))));

            verify(chatRoomService).syncMember(CHAT_ROOM_ID, USER_ID, ChatRoomRole.ADMIN);
            verifyNoMoreInteractions(chatRoomService);
        }

        private void stubLeagueMembership(Long userId, LeagueRole role) {
            LeagueMembership membership = new LeagueMembership();
            membership.setUserId(userId);
            membership.setRole(role);
            when(leagueMembershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(LEAGUE_ID, userId))
                    .thenReturn(Optional.of(membership));
        }
    }

    @Test
    void leagueWithoutChatRoom_doesNothing() {
        when(leagueChatRoomLookup.getChatRoomId(LEAGUE_ID)).thenReturn(null);

        listener.on(leagueEvent(List.of(added(USER_ID, LeagueRole.MEMBER)), List.of(), List.of()));

        verifyNoInteractions(chatRoomService, leagueMembershipRepository);
    }

    @Nested
    class Group {

        @BeforeEach
        void chatRoomExists() {
            when(groupChatRoomLookup.getChatRoomId(GROUP_ID)).thenReturn(CHAT_ROOM_ID);
        }

        @Test
        void added_activeAdmin_syncsAsAdmin() {
            GroupMembership membership = new GroupMembership();
            membership.setUserId(USER_ID);
            membership.setRole(GroupRole.ADMIN);
            when(groupMembershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, USER_ID))
                    .thenReturn(Optional.of(membership));

            listener.on(new GroupMembershipChangedEvent(
                    GROUP_ID,
                    List.of(new GroupMembershipChangedEvent.MembershipAdded(USER_ID, GroupRole.ADMIN)),
                    List.of(),
                    List.of(),
                    ACTOR_ID));

            verify(chatRoomService).syncMember(CHAT_ROOM_ID, USER_ID, ChatRoomRole.ADMIN);
            verifyNoMoreInteractions(chatRoomService);
        }

        @Test
        void removed_noActiveMembership_removesFromRoom() {
            when(groupMembershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, USER_ID))
                    .thenReturn(Optional.empty());

            listener.on(new GroupMembershipChangedEvent(GROUP_ID, List.of(), List.of(USER_ID), List.of(), ACTOR_ID));

            verify(chatRoomService).removeSyncedMember(CHAT_ROOM_ID, USER_ID);
            verifyNoMoreInteractions(chatRoomService);
        }
    }

    @Test
    void groupWithoutChatRoom_doesNothing() {
        when(groupChatRoomLookup.getChatRoomId(anyLong())).thenReturn(null);

        listener.on(new GroupMembershipChangedEvent(GROUP_ID, List.of(), List.of(USER_ID), List.of(), ACTOR_ID));

        verifyNoInteractions(chatRoomService, groupMembershipRepository);
    }

    @Test
    void onLeagueArchived_marksRoomReadOnly() {
        when(leagueChatRoomLookup.getChatRoomId(LEAGUE_ID)).thenReturn(CHAT_ROOM_ID);

        listener.on(new LeagueArchivedEvent(LEAGUE_ID, ACTOR_ID, 0));

        verify(chatRoomService).markReadOnly(CHAT_ROOM_ID);
        verifyNoMoreInteractions(chatRoomService);
    }

    @Test
    void onGroupArchived_marksRoomReadOnly() {
        when(groupChatRoomLookup.getChatRoomId(GROUP_ID)).thenReturn(CHAT_ROOM_ID);

        listener.on(new GroupArchivedEvent(GROUP_ID, List.of()));

        verify(chatRoomService).markReadOnly(CHAT_ROOM_ID);
        verifyNoMoreInteractions(chatRoomService);
    }

    @Test
    void onLeagueArchived_noRoom_logsAndSkips() {
        when(leagueChatRoomLookup.getChatRoomId(LEAGUE_ID)).thenReturn(null);

        listener.on(new LeagueArchivedEvent(LEAGUE_ID, ACTOR_ID, 0));

        verifyNoInteractions(chatRoomService);
    }

    @Test
    void onGroupArchived_noRoom_logsAndSkips() {
        when(groupChatRoomLookup.getChatRoomId(GROUP_ID)).thenReturn(null);

        listener.on(new GroupArchivedEvent(GROUP_ID, List.of()));

        verifyNoInteractions(chatRoomService);
    }

    private static LeagueMembershipChangedEvent leagueEvent(
            List<LeagueMembershipChangedEvent.MembershipAdded> added,
            List<Long> removed,
            List<LeagueMembershipChangedEvent.RoleChange> roleChanges) {
        return new LeagueMembershipChangedEvent(LEAGUE_ID, added, removed, roleChanges, ACTOR_ID);
    }

    private static LeagueMembershipChangedEvent.MembershipAdded added(Long userId, LeagueRole role) {
        return new LeagueMembershipChangedEvent.MembershipAdded(userId, role);
    }
}
