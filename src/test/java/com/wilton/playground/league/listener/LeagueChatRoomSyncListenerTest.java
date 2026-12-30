package com.wilton.playground.league.listener;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.league.casual.event.GroupArchivedEvent;
import com.wilton.playground.league.competition.event.LeagueArchivedEvent;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.event.MembershipChanged;
import com.wilton.playground.notification.service.ChatRoomService;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class LeagueChatRoomSyncListenerTest {

    private static final Long LEAGUE_ID = 10L;
    private static final Long GROUP_ID = 11L;
    private static final Long CHAT_ROOM_ID = 77L;
    private static final Long ACTOR_ID = 1L;
    private static final Long USER_ID = 42L;

    @Mock
    private ChatRoomService chatRoomService;

    private LeagueChatRoomSyncListener listener;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new LeagueChatRoomSyncListener(chatRoomService);
    }

    @Nested
    class Memberships {

        @ParameterizedTest
        @CsvSource({"ADMIN, ADMIN", "SCOREKEEPER, MEMBER", "MEMBER, MEMBER"})
        void joined_syncsWithTheRole(MembershipRole role, ChatRoomRole roleInTheRoom) {
            when(chatRoomService.findCommunityRoomId(LEAGUE_ID)).thenReturn(Optional.of(CHAT_ROOM_ID));

            listener.on(changed(CommunityKind.LEAGUE, LEAGUE_ID, null, role));

            verify(chatRoomService).syncMember(CHAT_ROOM_ID, USER_ID, roleInTheRoom);
            verifyNothingElseChanges(LEAGUE_ID);
        }

        @Test
        void roleChange_syncsTheNewRole() {
            when(chatRoomService.findCommunityRoomId(GROUP_ID)).thenReturn(Optional.of(CHAT_ROOM_ID));

            listener.on(changed(CommunityKind.GROUP, GROUP_ID, MembershipRole.ADMIN, MembershipRole.MEMBER));

            verify(chatRoomService).syncMember(CHAT_ROOM_ID, USER_ID, ChatRoomRole.MEMBER);
            verifyNothingElseChanges(GROUP_ID);
        }

        @Test
        void ended_removesFromRoom() {
            when(chatRoomService.findCommunityRoomId(GROUP_ID)).thenReturn(Optional.of(CHAT_ROOM_ID));

            listener.on(changed(CommunityKind.GROUP, GROUP_ID, MembershipRole.MEMBER, null));

            verify(chatRoomService).removeSyncedMember(CHAT_ROOM_ID, USER_ID);
            verifyNothingElseChanges(GROUP_ID);
        }

        @Test
        void withoutChatRoom_doesNothing() {
            when(chatRoomService.findCommunityRoomId(LEAGUE_ID)).thenReturn(Optional.empty());

            listener.on(changed(CommunityKind.LEAGUE, LEAGUE_ID, null, MembershipRole.MEMBER));

            verifyNothingElseChanges(LEAGUE_ID);
        }

        @Test
        void organization_hasNoRoomToLookFor() {
            listener.on(changed(CommunityKind.ORGANIZATION, 12L, null, MembershipRole.ADMIN));

            verifyNoInteractions(chatRoomService);
        }
    }

    @Test
    void onLeagueArchived_marksRoomReadOnly() {
        when(chatRoomService.findCommunityRoomId(LEAGUE_ID)).thenReturn(Optional.of(CHAT_ROOM_ID));

        listener.on(new LeagueArchivedEvent(LEAGUE_ID, ACTOR_ID, 0));

        verify(chatRoomService).markReadOnly(CHAT_ROOM_ID);
        verifyNothingElseChanges(LEAGUE_ID);
    }

    @Test
    void onGroupArchived_marksRoomReadOnly() {
        when(chatRoomService.findCommunityRoomId(GROUP_ID)).thenReturn(Optional.of(CHAT_ROOM_ID));

        listener.on(new GroupArchivedEvent(GROUP_ID));

        verify(chatRoomService).markReadOnly(CHAT_ROOM_ID);
        verifyNothingElseChanges(GROUP_ID);
    }

    @Test
    void onLeagueArchived_noRoom_logsAndSkips() {
        when(chatRoomService.findCommunityRoomId(LEAGUE_ID)).thenReturn(Optional.empty());

        listener.on(new LeagueArchivedEvent(LEAGUE_ID, ACTOR_ID, 0));

        verifyNothingElseChanges(LEAGUE_ID);
    }

    @Test
    void onGroupArchived_noRoom_logsAndSkips() {
        when(chatRoomService.findCommunityRoomId(GROUP_ID)).thenReturn(Optional.empty());

        listener.on(new GroupArchivedEvent(GROUP_ID));

        verifyNothingElseChanges(GROUP_ID);
    }

    private void verifyNothingElseChanges(Long communityId) {
        verify(chatRoomService).findCommunityRoomId(communityId);
        verifyNoMoreInteractions(chatRoomService);
    }

    private static MembershipChanged changed(
            CommunityKind kind, Long communityId, MembershipRole roleBefore, MembershipRole roleNow) {
        return new MembershipChanged(kind, communityId, USER_ID, roleBefore, roleNow, ACTOR_ID);
    }
}
