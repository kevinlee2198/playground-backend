package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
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
    private static final Long OWNER_ID = 100L;
    private static final Long EDITOR_ID = 8L;
    private static final Long LEAGUE_ID = 40L;
    private static final Long LEAGUE_ADMIN_ID = 41L;
    private static final GameAuthScope STANDALONE =
            new GameAuthScope(1L, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, null, false);
    private static final GameAuthScope LEAGUE_GAME =
            new GameAuthScope(2L, GameStatus.SCHEDULED, GameVisibility.PUBLIC, LEAGUE_ID, null, false);
    private static final GameOwnership OWNER_AND_EDITOR = new GameOwnership(OWNER_ID, List.of(EDITOR_ID));

    @Mock
    private FollowService followService;

    @Mock
    private GameParentAdmins gameParentAdmins;

    private SelfJoinAcrossABlock selfJoin;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        selfJoin = new SelfJoinAcrossABlock(followService, gameParentAdmins);
        when(gameParentAdmins.adminIds(LEAGUE_ID, null)).thenReturn(Set.of(LEAGUE_ADMIN_ID));
    }

    @Test
    void callerInABlockWithTheOwner_isStopped() {
        blockWith(OWNER_ID);

        assertThat(selfJoin.stops(STANDALONE, OWNER_AND_EDITOR, CALLER_ID)).isTrue();
    }

    @Test
    void callerInABlockWithAnEditor_isStopped() {
        blockWith(EDITOR_ID);

        assertThat(selfJoin.stops(STANDALONE, OWNER_AND_EDITOR, CALLER_ID)).isTrue();
    }

    @Test
    void leagueGame_callerInABlockWithALeagueAdmin_isStopped() {
        blockWith(LEAGUE_ADMIN_ID);

        assertThat(selfJoin.stops(LEAGUE_GAME, OWNER_AND_EDITOR, CALLER_ID)).isTrue();
    }

    @Test
    void noBlock_isNotStopped_oneBlockQueryOverTheOrganizers() {
        assertThat(selfJoin.stops(LEAGUE_GAME, OWNER_AND_EDITOR, CALLER_ID)).isFalse();

        verify(followService).blockedAmong(Set.of(CALLER_ID), Set.of(OWNER_ID, EDITOR_ID, LEAGUE_ADMIN_ID));
        verifyNoMoreInteractions(followService);
    }

    @Test
    void callerIsAnOrganizer_isNotStopped_neverQueriesBlocks() {
        when(followService.blockedAmong(anyCollection(), anyCollection())).thenReturn(Set.of(CALLER_ID));

        assertThat(selfJoin.stops(STANDALONE, new GameOwnership(CALLER_ID, List.of(EDITOR_ID)), CALLER_ID))
                .isFalse();
        assertThat(selfJoin.stops(STANDALONE, new GameOwnership(OWNER_ID, List.of(CALLER_ID)), CALLER_ID))
                .isFalse();
        assertThat(selfJoin.stops(LEAGUE_GAME, OWNER_AND_EDITOR, LEAGUE_ADMIN_ID))
                .isFalse();
        verifyNoInteractions(followService);
    }

    @Test
    void callerIsTheOwnerOrAnEditor_neverLooksUpParentAdmins() {
        selfJoin.stops(LEAGUE_GAME, new GameOwnership(CALLER_ID, List.of(EDITOR_ID)), CALLER_ID);
        selfJoin.stops(LEAGUE_GAME, new GameOwnership(OWNER_ID, List.of(CALLER_ID)), CALLER_ID);

        verifyNoInteractions(gameParentAdmins, followService);
    }

    @Test
    void standaloneGameWithNoOwner_onlyEditorsCount() {
        selfJoin.stops(STANDALONE, new GameOwnership(null, List.of(EDITOR_ID)), CALLER_ID);

        verify(followService).blockedAmong(Set.of(CALLER_ID), Set.of(EDITOR_ID));
    }

    private void blockWith(Long organizerId) {
        when(followService.blockedAmong(anyCollection(), anyCollection())).thenAnswer(invocation -> {
            Collection<Long> callers = invocation.getArgument(0);
            Collection<Long> organizers = invocation.getArgument(1);
            return callers.contains(CALLER_ID) && organizers.contains(organizerId) ? Set.of(CALLER_ID) : Set.of();
        });
    }
}
