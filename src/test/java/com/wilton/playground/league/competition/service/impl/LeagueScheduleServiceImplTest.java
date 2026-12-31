package com.wilton.playground.league.competition.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.lockOf;
import static com.wilton.playground.core.service.GameParentLocks.locked;
import static com.wilton.playground.core.service.GameParentLocks.lockedReadOnly;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.LeagueOfGame;
import com.wilton.playground.core.repository.GameResultRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.league.competition.event.GameForfeitedEvent;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import com.wilton.playground.league.exception.BatchCapExceededException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class LeagueScheduleServiceImplTest {

    private static final Long CREATOR_ID = 7L;
    private static final Long LEAGUE_ID = 100L;
    private static final Long SEASON_ID = 10L;
    private static final Long HOME_TEAM_ID = 50L;
    private static final Long AWAY_TEAM_ID = 51L;
    private static final Long GAME_ID = 300L;
    private static final Long HOME_SIDE_ID = 400L;
    private static final Long AWAY_SIDE_ID = 401L;
    private static final LocalDateTime LOCAL_START = LocalDateTime.parse("2026-06-01T11:00");

    @Mock
    private ScheduledGameCreator scheduledGameCreator;

    @Mock
    private GameSideRepository gameSideRepository;

    @Mock
    private GameResultRepository gameResultRepository;

    @Mock
    private LeagueGameReadGate leagueGameReadGate;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameActions gameActions;

    @Mock
    private GameLifecycleService gameLifecycleService;

    private LeagueScheduleServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LeagueScheduleServiceImpl(
                scheduledGameCreator,
                gameSideRepository,
                gameResultRepository,
                eventPublisher,
                new LeagueGameActs(gameWriteGate, leagueGameReadGate, gameActions),
                gameLifecycleService);
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                CREATOR_ID,
                "user7",
                "u7@example.com",
                "First",
                "Last",
                "User 7",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private Game game(Long id, Long leagueId, Long seasonId, GameStatus status) {
        Game g = new Game();
        g.setId(id);
        LeagueOfGame.setLeagueId(g, leagueId);
        g.setSeasonId(seasonId);
        g.setGameStatus(status);
        g.setSportType(SportType.BASKETBALL);
        g.setVisibility(GameVisibility.PUBLIC);
        return g;
    }

    private void stubArchivedLeagueOf(Game game) {
        when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(lockedReadOnly(game)));
        stubRefusal(new GameReadOnlyException());
    }

    private void stubRefusal(RuntimeException refusal) {
        doThrow(refusal).when(gameActions).require(anySet(), any(), any());
    }

    private static CreateScheduledGameRequest anyRequest() {
        return new CreateScheduledGameRequest(
                SEASON_ID, HOME_TEAM_ID, AWAY_TEAM_ID, LOCAL_START, null, null, GameVisibility.PUBLIC, null);
    }

    @Nested
    class CreateScheduledGame {

        @Test
        void delegatesToCreator() {
            CreateScheduledGameRequest request = anyRequest();
            PlaygroundPrincipal principal = principal();
            Game created = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(scheduledGameCreator.create(request, principal)).thenReturn(created);

            Game result = service.createScheduledGame(request, principal);

            assertThat(result).isSameAs(created);
            verify(scheduledGameCreator).create(request, principal);
        }

        @Test
        void creatorFailure_propagates() {
            when(scheduledGameCreator.create(any(), any())).thenThrow(new SeasonNotFoundException(SEASON_ID));

            assertThatThrownBy(() -> service.createScheduledGame(anyRequest(), principal()))
                    .isInstanceOf(SeasonNotFoundException.class);
        }
    }

    @Nested
    class CreateScheduledGames {

        @Test
        void emptyBatch_throwsBatchCapExceeded_withZeroCount() {
            assertThatThrownBy(() -> service.createScheduledGames(List.of(), principal()))
                    .isInstanceOf(BatchCapExceededException.class)
                    .satisfies(ex -> assertThat(((BatchCapExceededException) ex).getSubmittedCount())
                            .isZero());
        }

        @Test
        void nullBatch_throwsBatchCapExceeded_withZeroCount() {
            assertThatThrownBy(() -> service.createScheduledGames(null, principal()))
                    .isInstanceOf(BatchCapExceededException.class)
                    .satisfies(ex -> assertThat(((BatchCapExceededException) ex).getSubmittedCount())
                            .isZero());
        }

        @Test
        void overCap_throwsBatchCapExceeded_with51Count() {
            List<CreateScheduledGameRequest> overCap = new ArrayList<>();
            for (int i = 0; i < 51; i++) {
                overCap.add(anyRequest());
            }
            assertThatThrownBy(() -> service.createScheduledGames(overCap, principal()))
                    .isInstanceOf(BatchCapExceededException.class)
                    .satisfies(ex -> assertThat(((BatchCapExceededException) ex).getSubmittedCount())
                            .isEqualTo(51));
        }

        @Test
        void happyPath_twoSuccessItemsInOrder() {
            Game game1 = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            Game game2 = game(GAME_ID + 1, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(scheduledGameCreator.create(any(), any())).thenReturn(game1).thenReturn(game2);

            CreateScheduledGamesServiceResult result =
                    service.createScheduledGames(List.of(anyRequest(), anyRequest()), principal());

            assertThat(result.results()).hasSize(2);
            assertThat(result.results().get(0)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);
            assertThat(result.results().get(1)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);

            CreateScheduledGamesServiceResult.Item.Success s0 = (CreateScheduledGamesServiceResult.Item.Success)
                    result.results().get(0);
            CreateScheduledGamesServiceResult.Item.Success s1 = (CreateScheduledGamesServiceResult.Item.Success)
                    result.results().get(1);
            assertThat(s0.rowIndex()).isZero();
            assertThat(s0.game().getId()).isEqualTo(GAME_ID);
            assertThat(s1.rowIndex()).isEqualTo(1);
            assertThat(s1.game().getId()).isEqualTo(GAME_ID + 1);
        }

        @Test
        void mixedSuccessAndFailure_middleRowFailureDoesNotLeakToSiblings() {
            Game game0 = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            Game game2 = game(GAME_ID + 2, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(scheduledGameCreator.create(any(), any()))
                    .thenReturn(game0)
                    .thenThrow(new SeasonNotFoundException(SEASON_ID))
                    .thenReturn(game2);

            List<CreateScheduledGameRequest> requests = List.of(anyRequest(), anyRequest(), anyRequest());
            CreateScheduledGamesServiceResult result = service.createScheduledGames(requests, principal());

            assertThat(result.results()).hasSize(3);
            assertThat(result.results().get(0)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);
            assertThat(result.results().get(1)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Failure.class);
            assertThat(result.results().get(2)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);

            CreateScheduledGamesServiceResult.Item.Failure failure = (CreateScheduledGamesServiceResult.Item.Failure)
                    result.results().get(1);
            assertThat(failure.rowIndex()).isEqualTo(1);
            assertThat(failure.error()).isInstanceOf(SeasonNotFoundException.class);
        }
    }

    @Nested
    class ForfeitGame {

        @Test
        void forfeitGame_locksTheGame_thenAsks_thenLocksTheResult() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(g)));
            when(gameSideRepository.findGameIdById(HOME_SIDE_ID)).thenReturn(Optional.of(GAME_ID));
            when(gameLifecycleService.forfeit(GAME_ID)).thenReturn(g);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameResultRepository.save(any(GameResult.class))).thenAnswer(inv -> inv.getArgument(0));

            service.forfeitGame(GAME_ID, HOME_SIDE_ID, principal());

            InOrder order = inOrder(gameWriteGate, leagueGameReadGate, gameActions, gameResultRepository);
            order.verify(gameWriteGate).lockForWrite(GAME_ID);
            order.verify(leagueGameReadGate).requireReadableLeagueGame(eq(GAME_ID), any());
            order.verify(gameActions)
                    .require(eq(Set.of(GameQuestion.ofGame(GAME_ID, GameAction.FORFEIT))), lockOf(g), any());
            order.verify(gameResultRepository).findWithLockById(GAME_ID);
        }

        @Test
        void archived_admin_throwsLeagueArchived_resultRowNeverLocked() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.FINALIZED);
            when(gameSideRepository.findGameIdById(HOME_SIDE_ID)).thenReturn(Optional.of(GAME_ID));
            stubArchivedLeagueOf(g);

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_SIDE_ID, principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            assertThat(g.getGameStatus()).isEqualTo(GameStatus.FINALIZED);
            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameResultRepository, never()).save(any());
            verify(gameLifecycleService, never()).forfeit(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void archived_roleDenied_throwsInsufficientRole_notArchived() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            stubArchivedLeagueOf(g);
            stubRefusal(new AccessDeniedException("denied"));

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_SIDE_ID, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameLifecycleService, never()).forfeit(any());
        }

        @Test
        void archived_unreadableGame_throwsGameNotFound_notArchived() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            stubArchivedLeagueOf(g);
            doThrow(new GameNotFoundException()).when(leagueGameReadGate).requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_SIDE_ID, principal()))
                    .isInstanceOf(GameNotFoundException.class);

            verifyNoInteractions(gameActions);
            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameLifecycleService, never()).forfeit(any());
        }

        @Test
        void happyPath_fromScheduled_noPriorResult_newGameResultInserted() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(g)));
            when(gameSideRepository.findGameIdById(HOME_SIDE_ID)).thenReturn(Optional.of(GAME_ID));
            when(gameLifecycleService.forfeit(GAME_ID)).thenReturn(g);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameResultRepository.save(any(GameResult.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = service.forfeitGame(GAME_ID, HOME_SIDE_ID, principal());

            assertThat(result).isSameAs(g);
            verify(gameLifecycleService).forfeit(GAME_ID);

            ArgumentCaptor<GameResult> resultCaptor = ArgumentCaptor.forClass(GameResult.class);
            verify(gameResultRepository).save(resultCaptor.capture());
            GameResult saved = resultCaptor.getValue();
            assertThat(saved.getForfeitWinnerSideId()).isEqualTo(HOME_SIDE_ID);
            assertThat(saved.getReportedById()).isEqualTo(CREATOR_ID);
            assertThat(saved.getConfirmedById()).isEqualTo(CREATOR_ID);

            ArgumentCaptor<GameForfeitedEvent> eventCaptor = ArgumentCaptor.forClass(GameForfeitedEvent.class);
            verify(eventPublisher).publishEvent(eventCaptor.capture());
            assertThat(eventCaptor.getValue().winnerSideId()).isEqualTo(HOME_SIDE_ID);
            assertThat(eventCaptor.getValue().forfeitedById()).isEqualTo(CREATOR_ID);
        }

        @Test
        void happyPath_fromInProgress_withPriorReport_upsertsSameRow() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.IN_PROGRESS);
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(g)));
            when(gameSideRepository.findGameIdById(HOME_SIDE_ID)).thenReturn(Optional.of(GAME_ID));
            when(gameLifecycleService.forfeit(GAME_ID)).thenReturn(g);

            GameResult existingResult = new GameResult();
            existingResult.setId(GAME_ID);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(existingResult));
            when(gameResultRepository.save(any(GameResult.class))).thenAnswer(inv -> inv.getArgument(0));

            service.forfeitGame(GAME_ID, HOME_SIDE_ID, principal());

            ArgumentCaptor<GameResult> resultCaptor = ArgumentCaptor.forClass(GameResult.class);
            verify(gameResultRepository).save(resultCaptor.capture());
            GameResult saved = resultCaptor.getValue();
            assertThat(saved).isSameAs(existingResult);
            assertThat(saved.getForfeitWinnerSideId()).isEqualTo(HOME_SIDE_ID);
        }

        @Test
        void happyPath_fromComplete_becomesForfeited() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.COMPLETE);
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(g)));
            when(gameSideRepository.findGameIdById(HOME_SIDE_ID)).thenReturn(Optional.of(GAME_ID));
            when(gameLifecycleService.forfeit(GAME_ID)).thenReturn(g);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameResultRepository.save(any(GameResult.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = service.forfeitGame(GAME_ID, HOME_SIDE_ID, principal());

            assertThat(result).isSameAs(g);
            verify(gameLifecycleService).forfeit(GAME_ID);
        }

        @Test
        void gameNotFound_throwsGameNotFound() {
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_SIDE_ID, principal()))
                    .isInstanceOf(GameNotFoundException.class);
        }

        @Test
        void unreadableOrCasualGame_throwsGameNotFound_beforeRoleCheckAndWrites() {
            Game g = game(GAME_ID, null, null, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(g)));
            doThrow(new GameNotFoundException()).when(leagueGameReadGate).requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_SIDE_ID, principal()))
                    .isInstanceOf(GameNotFoundException.class);

            verifyNoInteractions(gameActions);
            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameLifecycleService, never()).forfeit(any());
        }

        @Test
        void aGameThatCannotBeForfeitedNow_throwsInvalidGameStatusTransition_withoutWrites() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.COMPLETE);
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(g)));
            stubRefusal(new WrongStateException());

            assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_SIDE_ID, principal()))
                    .isInstanceOfSatisfying(
                            InvalidGameStatusTransitionException.class,
                            e -> assertThat(e.getCurrentStatus()).isEqualTo(GameStatus.COMPLETE));

            verify(gameLifecycleService, never()).forfeit(any());
            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void aWinnerThatIsGone_orOfAnotherGame_isNotFound() {
            Game g = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(g)));
            when(gameSideRepository.findGameIdById(HOME_SIDE_ID))
                    .thenReturn(Optional.empty())
                    .thenReturn(Optional.of(GAME_ID + 999));

            for (int attempt = 0; attempt < 2; attempt++) {
                assertThatThrownBy(() -> service.forfeitGame(GAME_ID, HOME_SIDE_ID, principal()))
                        .isInstanceOf(ResourceNotFoundException.class);
            }

            verify(gameLifecycleService, never()).forfeit(any());
        }
    }
}
