package com.wilton.playground.league.listener;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.event.MembershipChanged;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class LostRoleGameEventsListenerTest {

    private static final Long USER_ID = 2L;

    @Mock
    private GameEventPublisher gameEventPublisher;

    private LostRoleGameEventsListener listener;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new LostRoleGameEventsListener(gameEventPublisher);
    }

    @ParameterizedTest
    @EnumSource(MembershipRole.class)
    void somebodyIsOut_isTold(MembershipRole roleBefore) {
        listener.on(changed(roleBefore, null));

        verify(gameEventPublisher).pushRoleLost(USER_ID);
    }

    @ParameterizedTest
    @EnumSource(
            value = MembershipRole.class,
            names = {"SCOREKEEPER", "MEMBER"})
    void anAdministratorOfALeagueGetsAnotherRole_isTold(MembershipRole roleNow) {
        listener.on(changed(MembershipRole.ADMIN, roleNow));

        verify(gameEventPublisher).pushRoleLost(USER_ID);
    }

    @ParameterizedTest
    @EnumSource(CommunityKind.class)
    void anAdministratorBecomesAMember_isTold(CommunityKind kind) {
        listener.on(new MembershipChanged(kind, 10L, USER_ID, MembershipRole.ADMIN, MembershipRole.MEMBER, 9L));

        verify(gameEventPublisher).pushRoleLost(USER_ID);
    }

    @ParameterizedTest
    @EnumSource(MembershipRole.class)
    void somebodyComesIn_isNotTold(MembershipRole roleNow) {
        listener.on(changed(null, roleNow));

        verifyNoInteractions(gameEventPublisher);
    }

    @Test
    void aMemberBecomesAnAdministrator_isNotTold() {
        listener.on(changed(MembershipRole.MEMBER, MembershipRole.ADMIN));

        verifyNoInteractions(gameEventPublisher);
    }

    private static MembershipChanged changed(MembershipRole roleBefore, MembershipRole roleNow) {
        return new MembershipChanged(CommunityKind.LEAGUE, 10L, USER_ID, roleBefore, roleNow, 9L);
    }
}
