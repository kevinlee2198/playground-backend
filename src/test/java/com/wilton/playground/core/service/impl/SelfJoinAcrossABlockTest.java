package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.service.GameCommunityAccessLookup;
import com.wilton.playground.core.service.GameCommunityAccessLookup.CommunityAccess;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParentAdmins;
import com.wilton.playground.user.service.FollowService;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class SelfJoinAcrossABlockTest {

    private static final Long CALLER_ID = 7L;
    private static final PlaygroundPrincipal CALLER = TestConstants.principal(CALLER_ID);
    private static final Long OWNER_ID = 100L;
    private static final Long EDITOR_ID = 8L;
    private static final Long LEAGUE_ID = 40L;
    private static final Long GROUP_ID = 50L;
    private static final Long LEAGUE_ADMIN_ID = 41L;
    private static final GameAuthScope STANDALONE =
            new GameAuthScope(1L, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, null, false, false);
    private static final GameAuthScope LEAGUE_GAME =
            new GameAuthScope(2L, GameStatus.SCHEDULED, GameVisibility.PUBLIC, LEAGUE_ID, null, false, false);
    private static final GameAuthScope GROUP_GAME =
            new GameAuthScope(3L, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, GROUP_ID, false, false);
    private static final GameOwnership OWNER_AND_EDITOR = new GameOwnership(OWNER_ID, List.of(EDITOR_ID));

    @Mock
    private FollowService followService;

    @Mock
    private GameParentAdmins gameParentAdmins;

    @Mock
    private GameCommunityAccessLookup communityAccessLookup;

    private SelfJoinAcrossABlock selfJoin;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        selfJoin = new SelfJoinAcrossABlock(followService, gameParentAdmins, communityAccessLookup);
        when(gameParentAdmins.adminIds(LEAGUE_ID, null)).thenReturn(Set.of(LEAGUE_ADMIN_ID));
        memberOf();
    }

    @Test
    void callerInABlockWithTheOwner_isStopped() {
        blockWith(OWNER_ID);

        assertThat(selfJoin.stops(STANDALONE, OWNER_AND_EDITOR, CALLER)).isTrue();
    }

    @Test
    void callerInABlockWithAnEditor_isStopped() {
        blockWith(EDITOR_ID);

        assertThat(selfJoin.stops(STANDALONE, OWNER_AND_EDITOR, CALLER)).isTrue();
    }

    @Test
    void leagueGame_callerInABlockWithALeagueAdmin_isStopped() {
        blockWith(LEAGUE_ADMIN_ID);

        assertThat(selfJoin.stops(LEAGUE_GAME, OWNER_AND_EDITOR, CALLER)).isTrue();
    }

    @Test
    void groupGame_aMemberOfThatGroup_isNotStopped_andAnybodyElseIs() {
        blockWith(OWNER_ID);

        assertThat(selfJoin.stops(GROUP_GAME, OWNER_AND_EDITOR, CALLER)).isTrue();
        memberOf(51L);
        assertThat(selfJoin.stops(GROUP_GAME, OWNER_AND_EDITOR, CALLER)).isTrue();
        memberOf(GROUP_ID);
        assertThat(selfJoin.stops(GROUP_GAME, OWNER_AND_EDITOR, CALLER)).isFalse();
    }

    @Test
    void aVisitor_isNotStopped() {
        assertThat(selfJoin.stops(STANDALONE, OWNER_AND_EDITOR, null)).isFalse();

        verifyNoInteractions(followService);
    }

    @Test
    void noBlock_isNotStopped_oneBlockQueryOverTheOrganizers() {
        assertThat(selfJoin.stops(LEAGUE_GAME, OWNER_AND_EDITOR, CALLER)).isFalse();

        verify(followService).blockedAmong(Set.of(CALLER_ID), Set.of(OWNER_ID, EDITOR_ID, LEAGUE_ADMIN_ID));
        verifyNoMoreInteractions(followService);
    }

    @Test
    void callerIsAnOrganizer_isNotStopped_neverQueriesBlocks() {
        when(followService.blockedAmong(anyCollection(), anyCollection())).thenReturn(Set.of(CALLER_ID));

        assertThat(selfJoin.stops(STANDALONE, new GameOwnership(CALLER_ID, List.of(EDITOR_ID)), CALLER))
                .isFalse();
        assertThat(selfJoin.stops(STANDALONE, new GameOwnership(OWNER_ID, List.of(CALLER_ID)), CALLER))
                .isFalse();
        assertThat(selfJoin.stops(LEAGUE_GAME, OWNER_AND_EDITOR, TestConstants.principal(LEAGUE_ADMIN_ID)))
                .isFalse();
        verifyNoInteractions(followService);
    }

    @Test
    void callerIsTheOwnerOrAnEditor_neverLooksUpParentAdmins() {
        selfJoin.stops(LEAGUE_GAME, new GameOwnership(CALLER_ID, List.of(EDITOR_ID)), CALLER);
        selfJoin.stops(LEAGUE_GAME, new GameOwnership(OWNER_ID, List.of(CALLER_ID)), CALLER);

        verifyNoInteractions(gameParentAdmins, followService);
    }

    @Test
    void standaloneGameWithNoOwner_onlyEditorsCount() {
        selfJoin.stops(STANDALONE, new GameOwnership(null, List.of(EDITOR_ID)), CALLER);

        verify(followService).blockedAmong(Set.of(CALLER_ID), Set.of(EDITOR_ID));
    }

    private void memberOf(Long... groupIds) {
        when(communityAccessLookup.load(any()))
                .thenReturn(new CommunityAccess(Set.of(groupIds), Set.of(), Set.of(), Set.of(), Set.of()));
    }

    private void blockWith(Long organizerId) {
        when(followService.blockedAmong(anyCollection(), anyCollection())).thenAnswer(invocation -> {
            Collection<Long> callers = invocation.getArgument(0);
            Collection<Long> organizers = invocation.getArgument(1);
            return callers.contains(CALLER_ID) && organizers.contains(organizerId) ? Set.of(CALLER_ID) : Set.of();
        });
    }
}
