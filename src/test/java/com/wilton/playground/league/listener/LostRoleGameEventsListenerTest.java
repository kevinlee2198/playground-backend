package com.wilton.playground.league.listener;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class LostRoleGameEventsListenerTest {

    private static final Long ADDED_ID = 1L;
    private static final Long REMOVED_ID = 2L;
    private static final Long PROMOTED_ID = 3L;
    private static final Long DEMOTED_ID = 4L;

    @Mock
    private GameEventPublisher gameEventPublisher;

    private LostRoleGameEventsListener listener;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new LostRoleGameEventsListener(gameEventPublisher);
    }

    @Test
    void league_onlyThoseWhoLostARole() {
        listener.on(new LeagueMembershipChangedEvent(
                10L,
                List.of(new LeagueMembershipChangedEvent.MembershipAdded(ADDED_ID, LeagueRole.ADMIN)),
                List.of(REMOVED_ID),
                List.of(
                        new LeagueMembershipChangedEvent.RoleChange(PROMOTED_ID, LeagueRole.ADMIN),
                        new LeagueMembershipChangedEvent.RoleChange(DEMOTED_ID, LeagueRole.MEMBER)),
                9L));

        verifyOnlyThoseWhoLostARole();
    }

    @Test
    void group_onlyThoseWhoLostARole() {
        listener.on(new GroupMembershipChangedEvent(
                10L,
                List.of(new GroupMembershipChangedEvent.MembershipAdded(ADDED_ID, GroupRole.MEMBER)),
                List.of(REMOVED_ID),
                List.of(
                        new GroupMembershipChangedEvent.RoleChange(PROMOTED_ID, GroupRole.ADMIN),
                        new GroupMembershipChangedEvent.RoleChange(DEMOTED_ID, GroupRole.MEMBER)),
                9L));

        verifyOnlyThoseWhoLostARole();
    }

    private void verifyOnlyThoseWhoLostARole() {
        verify(gameEventPublisher).pushRoleLost(REMOVED_ID);
        verify(gameEventPublisher).pushRoleLost(DEMOTED_ID);
        verifyNoMoreInteractions(gameEventPublisher);
    }
}
