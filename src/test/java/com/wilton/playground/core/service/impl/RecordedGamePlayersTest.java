package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSelfRemoval;
import com.wilton.playground.core.domain.GameUserId;
import com.wilton.playground.core.repository.GameSelfRemovalRepository;
import com.wilton.playground.core.repository.GameTagRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameParticipantRemovalHook;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class RecordedGamePlayersTest {

    private static final Long GAME_ID = 4L;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private IndividualParticipantRepository individualParticipantRepository;

    @Mock
    private GameTagRepository gameTagRepository;

    @Mock
    private GameSelfRemovalRepository gameSelfRemovalRepository;

    @Mock
    private GameParticipantRemovalHook firstHook;

    @Mock
    private GameParticipantRemovalHook secondHook;

    private RecordedGamePlayers players;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        players = new RecordedGamePlayers(
                teamInstanceRepository,
                individualParticipantRepository,
                gameTagRepository,
                gameSelfRemovalRepository,
                List.of(firstHook, secondHook));
    }

    @Nested
    class AccountsOn {

        @Test
        void accountsOn_unionOfTeamAndIndividualAccounts() {
            when(teamInstanceRepository.findUserIdsByGameId(GAME_ID)).thenReturn(Set.of(5L, 9L));
            when(individualParticipantRepository.findUserIdsByGameId(GAME_ID)).thenReturn(Set.of(9L, 12L));

            assertThat(players.accountsOn(GAME_ID)).containsExactlyInAnyOrder(5L, 9L, 12L);
        }
    }

    @Nested
    class Left {

        @Test
        void left_runsEveryHookWithTheSport_deletesTags_recordsTheActorOnly() {
            Set<Long> leaving = Set.of(5L, 9L);

            players.left(basketballGame(), leaving, 9L);

            InOrder order = inOrder(firstHook, secondHook, gameTagRepository, gameSelfRemovalRepository);
            order.verify(firstHook).onAccountsRemoved(GAME_ID, SportType.BASKETBALL, leaving);
            order.verify(secondHook).onAccountsRemoved(GAME_ID, SportType.BASKETBALL, leaving);
            order.verify(gameTagRepository).deleteForGameAndUsers(GAME_ID, leaving);
            order.verify(gameSelfRemovalRepository).existsById(new GameUserId(GAME_ID, 9L));
            ArgumentCaptor<GameSelfRemoval> saved = ArgumentCaptor.forClass(GameSelfRemoval.class);
            order.verify(gameSelfRemovalRepository).save(saved.capture());
            assertThat(saved.getAllValues())
                    .singleElement()
                    .extracting(GameSelfRemoval::getId)
                    .isEqualTo(new GameUserId(GAME_ID, 9L));
        }

        @Test
        void left_actorNotAmongThem_recordsNothing() {
            players.left(basketballGame(), Set.of(5L, 9L), 1L);

            verify(firstHook).onAccountsRemoved(GAME_ID, SportType.BASKETBALL, Set.of(5L, 9L));
            verify(gameTagRepository).deleteForGameAndUsers(GAME_ID, Set.of(5L, 9L));
            verifyNoInteractions(gameSelfRemovalRepository);
        }

        @Test
        void left_actorAlreadyRecorded_insertsNothing() {
            when(gameSelfRemovalRepository.existsById(new GameUserId(GAME_ID, 9L)))
                    .thenReturn(true);

            players.left(basketballGame(), Set.of(9L), 9L);

            verify(gameSelfRemovalRepository).existsById(new GameUserId(GAME_ID, 9L));
            verify(gameSelfRemovalRepository, never()).save(any());
        }

        @Test
        void left_empty_doesNothing() {
            players.left(basketballGame(), Set.of(), 9L);

            verifyNoInteractions(firstHook, secondHook, gameTagRepository, gameSelfRemovalRepository);
        }
    }

    @Nested
    class Rejoined {

        @Test
        void rejoined_deletesThatRow() {
            players.rejoined(GAME_ID, 9L);

            verify(gameSelfRemovalRepository).deleteForGameAndUser(GAME_ID, 9L);
            verifyNoInteractions(firstHook, secondHook, gameTagRepository);
        }
    }

    @Nested
    class SelfRemoved {

        @Test
        void selfRemoved_empty_runsNoQuery() {
            assertThat(players.selfRemoved(GAME_ID, Set.of())).isEmpty();

            verifyNoInteractions(gameSelfRemovalRepository);
        }

        @Test
        void selfRemoved_answersTheRepositoryRead() {
            when(gameSelfRemovalRepository.findUserIdsInGame(GAME_ID, Set.of(5L, 9L)))
                    .thenReturn(Set.of(9L));

            assertThat(players.selfRemoved(GAME_ID, Set.of(5L, 9L))).containsExactly(9L);
        }
    }

    private static Game basketballGame() {
        Game game = new Game();
        game.setId(GAME_ID);
        game.setSportType(SportType.BASKETBALL);
        return game;
    }
}
