package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAddNotice;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.GameSelfRemoval;
import com.wilton.playground.core.domain.GameTag;
import com.wilton.playground.core.domain.GameUserId;
import com.wilton.playground.core.repository.GameAddNoticeRepository;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameSelfRemovalRepository;
import com.wilton.playground.core.repository.GameTagRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameParticipantRemovalHook;
import com.wilton.playground.core.service.dto.event.AddedToGameNotificationEvent;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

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
    private GameAddNoticeRepository gameAddNoticeRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private GameMemberRepository gameMemberRepository;

    @Mock
    private GameParticipantRemovalHook firstHook;

    @Mock
    private GameParticipantRemovalHook secondHook;

    @Captor
    private ArgumentCaptor<List<GameTag>> tags;

    @Captor
    private ArgumentCaptor<List<GameAddNotice>> notices;

    private RecordedGamePlayers players;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        players = new RecordedGamePlayers(
                teamInstanceRepository,
                individualParticipantRepository,
                gameTagRepository,
                gameSelfRemovalRepository,
                gameAddNoticeRepository,
                applicationEventPublisher,
                gameMemberRepository,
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

    @Nested
    class Added {

        private static final Long ACTOR_ID = 1L;

        @Test
        void added_savesOneTagPerAccount_noticesNewRecipients_publishesOneEvent_idsAscending() {
            when(gameAddNoticeRepository.findUserIdsInGame(GAME_ID, Set.of(5L, 9L, 12L)))
                    .thenReturn(Set.of(9L));

            players.added(GAME_ID, Set.of(12L, 9L, 5L), ACTOR_ID);

            InOrder order = inOrder(gameTagRepository, gameAddNoticeRepository, applicationEventPublisher);
            order.verify(gameTagRepository).saveAll(tags.capture());
            order.verify(gameAddNoticeRepository).findUserIdsInGame(GAME_ID, Set.of(5L, 9L, 12L));
            order.verify(gameAddNoticeRepository).saveAll(notices.capture());
            order.verify(applicationEventPublisher)
                    .publishEvent(new AddedToGameNotificationEvent(GAME_ID, ACTOR_ID, List.of(5L, 12L)));
            assertThat(tags.getValue())
                    .extracting(GameTag::getId, GameTag::getTaggedById)
                    .containsExactlyInAnyOrder(
                            tuple(new GameUserId(GAME_ID, 5L), ACTOR_ID),
                            tuple(new GameUserId(GAME_ID, 9L), ACTOR_ID),
                            tuple(new GameUserId(GAME_ID, 12L), ACTOR_ID));
            assertThat(notices.getValue())
                    .extracting(GameAddNotice::getId)
                    .containsExactlyInAnyOrder(new GameUserId(GAME_ID, 5L), new GameUserId(GAME_ID, 12L));
            verifyNoMoreInteractions(applicationEventPublisher);
        }

        @Test
        void added_recipientAlreadyNoticed_tagOnly_noNoticeNoEvent() {
            when(gameAddNoticeRepository.findUserIdsInGame(GAME_ID, Set.of(9L))).thenReturn(Set.of(9L));

            players.added(GAME_ID, Set.of(9L), ACTOR_ID);

            verify(gameTagRepository).saveAll(tags.capture());
            assertThat(tags.getValue()).extracting(GameTag::getId).containsExactly(new GameUserId(GAME_ID, 9L));
            verify(gameAddNoticeRepository, never()).saveAll(any());
            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void added_actorAmongThem_isNeverTaggedOrNoticed() {
            players.added(GAME_ID, Set.of(ACTOR_ID), ACTOR_ID);

            verifyNoInteractions(gameTagRepository, gameAddNoticeRepository, applicationEventPublisher);

            players.added(GAME_ID, Set.of(ACTOR_ID, 9L), ACTOR_ID);

            verify(gameTagRepository).saveAll(tags.capture());
            assertThat(tags.getValue()).extracting(GameTag::getId).containsExactly(new GameUserId(GAME_ID, 9L));
            verify(gameAddNoticeRepository).findUserIdsInGame(GAME_ID, Set.of(9L));
            verify(gameAddNoticeRepository).saveAll(notices.capture());
            assertThat(notices.getValue())
                    .extracting(GameAddNotice::getId)
                    .containsExactly(new GameUserId(GAME_ID, 9L));
            verify(applicationEventPublisher)
                    .publishEvent(new AddedToGameNotificationEvent(GAME_ID, ACTOR_ID, List.of(9L)));
        }

        @Test
        void added_empty_savesAndPublishesNothing() {
            players.added(GAME_ID, Set.of(), ACTOR_ID);

            verifyNoInteractions(gameTagRepository, gameAddNoticeRepository, applicationEventPublisher);
        }
    }

    @Nested
    class SelfRemovedVisibleTo {

        private static final Long VIEWER_ID = 3L;

        @Test
        void selfRemovedVisibleTo_ownerAndEditorGames_only_idsAscending() {
            when(gameMemberRepository.findByGame_IdInAndUser_Id(Set.of(1L, 2L, 5L), VIEWER_ID))
                    .thenReturn(List.of(member(1L, GameRole.OWNER), member(2L, GameRole.EDITOR)));
            when(gameSelfRemovalRepository.findById_GameIdIn(Set.of(1L, 2L)))
                    .thenReturn(List.of(
                            new GameSelfRemoval(1L, 12L), new GameSelfRemoval(2L, 7L), new GameSelfRemoval(1L, 9L)));

            assertThat(players.selfRemovedVisibleTo(Set.of(1L, 2L, 5L), VIEWER_ID))
                    .containsOnly(entry(1L, List.of(9L, 12L)), entry(2L, List.of(7L)));
            verify(gameSelfRemovalRepository).findById_GameIdIn(Set.of(1L, 2L));
        }

        @Test
        void selfRemovedVisibleTo_viewerOrganizesNone_noSelfRemovalQuery() {
            when(gameMemberRepository.findByGame_IdInAndUser_Id(Set.of(5L), VIEWER_ID))
                    .thenReturn(List.of());

            assertThat(players.selfRemovedVisibleTo(Set.of(5L), VIEWER_ID)).isEmpty();
            verifyNoInteractions(gameSelfRemovalRepository);
        }

        @Test
        void selfRemovedVisibleTo_nullOrAnonymousViewer_empty_noQuery() {
            assertThat(players.selfRemovedVisibleTo(Set.of(1L), null)).isEmpty();
            assertThat(players.selfRemovedVisibleTo(
                            Set.of(1L), SecurityUtil.getAnonymousUser().id()))
                    .isEmpty();

            verifyNoInteractions(gameMemberRepository, gameSelfRemovalRepository);
        }

        private static GameMember member(Long gameId, GameRole role) {
            Game game = new Game();
            game.setId(gameId);
            GameMember member = new GameMember();
            member.setGame(game);
            member.setRole(role);
            return member;
        }
    }

    private static Game basketballGame() {
        Game game = new Game();
        game.setId(GAME_ID);
        game.setSportType(SportType.BASKETBALL);
        return game;
    }
}
