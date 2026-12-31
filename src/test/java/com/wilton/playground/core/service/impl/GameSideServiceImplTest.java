package com.wilton.playground.core.service.impl;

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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.AudienceOfGame;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideRosterRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.security.ShareTokens;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameSideAction;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.AddSideRequest;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

class GameSideServiceImplTest {

    private static final Long GAME_ID = 1L;
    private static final Long SIDE_ID = 10L;
    private static final String TOKEN = ShareTokens.newToken();
    private static final Long OWNER_ID = 1L;
    private static final Long ATHLETE_USER_ID = 9L;
    private static final Long ATHLETE_ID = 90L;
    private static final GameQuestion ADDING = GameQuestion.ofGame(GAME_ID, GameAction.ADD_PARTICIPANTS);
    private static final PlaygroundPrincipal OWNER = TestConstants.principal(OWNER_ID);
    private static final PlaygroundPrincipal ATHLETE = TestConstants.principal(ATHLETE_USER_ID);

    private final Game game = new Game();
    private final GameSide side = new GameSide();

    private GameSideService service;

    @Mock
    private GameSideRepository gameSideRepository;

    @Mock
    private GameAthleteRepository gameAthleteRepository;

    @Mock
    private GameAthleteAdder gameAthleteAdder;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private GameAnswers gameAnswers;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private GameInviteeResolver gameInviteeResolver;

    @Mock
    private PersonService personService;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private RecordedGameAthletes recordedGameAthletes;

    @Mock
    private GameActions gameActions;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameSideServiceImpl(
                gameSideRepository,
                gameAthleteRepository,
                gameAthleteAdder,
                new SidePermissions(
                        gameRepository,
                        gameAthleteRepository,
                        gameOwnershipResolver,
                        gameInviteeResolver,
                        new GamePermissionPrincipals(_ -> TestConstants.NO_COMMUNITIES, mock()),
                        permissionService),
                new GameSides(gameSideRepository, gameAthleteRepository, gameMetadataService),
                gameAnswers,
                gameEventPublisher,
                personService,
                gameWriteGate,
                recordedGameAthletes,
                gameActions,
                mock());

        game.setId(GAME_ID);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.now().minusSeconds(60));
        AudienceOfGame.setAudience(game, GameVisibility.PUBLIC);
        side.setId(SIDE_ID);
        side.setGame(game);
        TennisGameMetadata doubles = new TennisGameMetadata();
        doubles.setFormat(TennisFormat.DOUBLES);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(doubles);
        when(gameRepository.findAuthRowsByIdIn(List.of(GAME_ID))).thenReturn(List.of(new AuthRow(GAME_ID)));
        when(gameOwnershipResolver.resolve(GAME_ID))
                .thenReturn(new GameOwnershipResolver.GameOwnership(OWNER_ID, List.of()));
        when(gameInviteeResolver.resolve(GAME_ID))
                .thenReturn(new GameInviteeResolver.GameInvitees(List.of(), List.of()));
        when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(game)));
        when(gameSideRepository.findGameIdById(SIDE_ID)).thenReturn(Optional.of(GAME_ID));
        when(gameSideRepository.findWithLockById(SIDE_ID)).thenReturn(Optional.of(side));
        when(gameAthleteRepository.findRosterRowsInGame(GAME_ID, Set.of(ATHLETE_ID)))
                .thenReturn(List.of(place(ATHLETE_ID, ATHLETE_USER_ID)));
        permit(true);
    }

    @Test
    void aLockedGame_isTakenOnlyInsideTheCallersTransaction() {
        List<Method> takingALock = Arrays.stream(GameSideServiceImpl.class.getMethods())
                .filter(method -> List.of(method.getParameterTypes()).contains(LockedGame.class))
                .toList();

        assertThat(takingALock)
                .hasSize(3)
                .allSatisfy(method -> assertThat(
                                method.getAnnotation(Transactional.class).propagation())
                        .isEqualTo(Propagation.MANDATORY));
    }

    @Nested
    class Adding {

        private static final UUID REQUEST_ID = UUID.randomUUID();

        @Test
        void aSide_asksForAddingATeam_beforeItIsSaved() {
            when(gameSideRepository.nextSideNumber(GAME_ID)).thenReturn(2);
            when(gameSideRepository.save(any(GameSide.class))).thenAnswer(invocation -> invocation.getArgument(0));

            GameSide saved = service.addSide(
                    locked(game),
                    new AddSideRequest(REQUEST_ID, GAME_ID, "Home", "Dark shirts", Set.of(5L), 40L, "#fff"),
                    OWNER);

            assertThat(saved.getSideNumber()).isEqualTo(2);
            assertThat(saved.getName()).isEqualTo("Home");
            assertThat(saved.getDescription()).isEqualTo("Dark shirts");
            assertThat(saved.getLeagueTeamId()).isEqualTo(40L);
            assertThat(saved.getColor()).isEqualTo("#fff");
            assertThat(saved.getRequestId()).isEqualTo(REQUEST_ID);
            InOrder order = inOrder(gameActions, gameSideRepository, gameAthleteAdder, gameEventPublisher);
            order.verify(gameActions)
                    .require(eq(Set.of(GameQuestion.ofGame(GAME_ID, GameAction.ADD_TEAM))), lockOf(game), eq(OWNER));
            order.verify(gameSideRepository).save(saved);
            order.verify(gameAthleteAdder).addAccounts(saved, Set.of(5L));
            order.verify(gameEventPublisher).pushGameChanged(GAME_ID);
        }

        @Test
        void oneself_isJoiningOrAdding_andAnybodyElseIsAdding() {
            doThrow(new AccessDeniedException("no")).when(gameActions).requireWithLink(anySet(), any(), any(), any());

            assertDenied(() -> service.addAthlete(locked(game), athlete(ATHLETE_USER_ID, null), ATHLETE));
            assertDenied(() -> service.addAthlete(locked(game), athlete(5L, null), ATHLETE));
            assertDenied(() -> service.addAthlete(locked(game), athlete(null, "Dave"), ATHLETE));

            InOrder order = inOrder(gameActions);
            order.verify(gameActions)
                    .requireWithLink(
                            eq(Set.of(GameQuestion.ofSide(GAME_ID, SIDE_ID, GameSideAction.JOIN), ADDING)),
                            lockOf(game),
                            eq(TOKEN),
                            eq(ATHLETE));
            order.verify(gameActions, times(2))
                    .requireWithLink(eq(Set.of(ADDING)), lockOf(game), eq(TOKEN), eq(ATHLETE));
            verifyNoInteractions(gameAthleteAdder, personService, gameEventPublisher);
        }

        private AddAthleteRequest athlete(Long userId, String guestName) {
            return new AddAthleteRequest(REQUEST_ID, GAME_ID, SIDE_ID, userId, guestName, null, TOKEN);
        }
    }

    @Nested
    class Moving {

        private final GameSide otherSide = new GameSide();

        @BeforeEach
        void theAthleteIsOnTheOtherSide() {
            otherSide.setId(11L);
            otherSide.setGame(game);
            when(gameSideRepository.findWithLockByGame_IdOrderByIdAsc(GAME_ID)).thenReturn(List.of(side, otherSide));
            when(gameAthleteRepository.findRosterRowsInGame(GAME_ID, List.of(ATHLETE_ID)))
                    .thenReturn(List.of(place(ATHLETE_ID, ATHLETE_USER_ID)));
        }

        @Test
        void aCallerWithoutTheRight_waitsForNoLock() {
            permit(false);

            assertDenied(() -> service.moveAthlete(ATHLETE_ID, SIDE_ID, TOKEN, OWNER));
            assertDenied(() -> service.moveAthlete(ATHLETE_ID, SIDE_ID, TOKEN, ATHLETE));
            assertDenied(() -> service.moveAthlete(91L, SIDE_ID, TOKEN, OWNER));

            verifyNoInteractions(gameWriteGate);
        }

        @Test
        void oneself_isJoiningOrAdding_andAnybodyElseIsAdding_askedBehindTheLock() {
            GameAthlete athlete = athleteOnTheOtherSide(Person.ofAccount(ATHLETE_USER_ID));
            doThrow(new AccessDeniedException("no")).when(gameActions).requireWithLink(anySet(), any(), any(), any());

            assertDenied(() -> service.moveAthlete(ATHLETE_ID, SIDE_ID, TOKEN, ATHLETE));
            assertDenied(() -> service.moveAthlete(ATHLETE_ID, SIDE_ID, TOKEN, OWNER));
            GameAthlete guest = athleteOnTheOtherSide(Person.guest("Dave", OWNER_ID));
            assertDenied(() -> service.moveAthlete(ATHLETE_ID, SIDE_ID, TOKEN, OWNER));

            InOrder order = inOrder(gameWriteGate, gameActions);
            order.verify(gameWriteGate).lockForWrite(GAME_ID);
            order.verify(gameActions)
                    .requireWithLink(
                            eq(Set.of(GameQuestion.ofSide(GAME_ID, SIDE_ID, GameSideAction.JOIN), ADDING)),
                            lockOf(game),
                            eq(TOKEN),
                            eq(ATHLETE));
            order.verify(gameWriteGate).lockForWrite(GAME_ID);
            order.verify(gameActions).requireWithLink(eq(Set.of(ADDING)), lockOf(game), eq(TOKEN), eq(OWNER));
            order.verify(gameWriteGate).lockForWrite(GAME_ID);
            order.verify(gameActions).requireWithLink(eq(Set.of(ADDING)), lockOf(game), eq(TOKEN), eq(OWNER));
            assertThat(List.of(athlete, guest)).extracting(GameAthlete::getSide).containsOnly(otherSide);
            verifyNoInteractions(gameEventPublisher);
        }

        private GameAthlete athleteOnTheOtherSide(Person person) {
            GameAthlete athlete = spy(new GameAthlete(otherSide, person));
            when(athlete.isPlays()).thenReturn(true);
            when(gameAthleteRepository.findByIdAndGame_Id(ATHLETE_ID, GAME_ID)).thenReturn(Optional.of(athlete));
            return athlete;
        }
    }

    @Nested
    class Removing {

        @Test
        void aCallerWithoutTheRight_waitsForNoLock() {
            permit(false);

            assertDenied(() -> service.removeAthletes(GAME_ID, Set.of(ATHLETE_ID), OWNER));
            assertDenied(() -> service.removeSide(SIDE_ID, OWNER));

            verifyNoInteractions(gameWriteGate);
        }

        @Test
        void aRightLostWhileWaitingForTheLock_isMissed() {
            when(permissionService.hasPermission(
                            any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                    .thenReturn(answer(true), answer(false), answer(true), answer(false));
            doThrow(new AccessDeniedException("no")).when(gameActions).require(anySet(), any(), any());

            assertDenied(() -> service.removeAthletes(GAME_ID, Set.of(ATHLETE_ID), OWNER));
            assertDenied(() -> service.removeSide(SIDE_ID, OWNER));

            assertNothingRemoved();
        }

        @Test
        void aGameOfAnArchivedLeague_keepsItsSides() {
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(lockedReadOnly(game)));

            assertThatThrownBy(() -> service.removeAthletes(GAME_ID, Set.of(ATHLETE_ID), OWNER))
                    .isInstanceOf(GameReadOnlyException.class);
            assertThatThrownBy(() -> service.removeSide(SIDE_ID, OWNER)).isInstanceOf(GameReadOnlyException.class);

            assertNothingRemoved();
        }

        @Test
        void aGameOrASideThatIsGone_isMissing() {
            when(gameRepository.findAuthRowsByIdIn(List.of(GAME_ID))).thenReturn(List.of());

            assertMissing(() -> service.removeAthletes(GAME_ID, Set.of(ATHLETE_ID), OWNER), "game", GAME_ID);
            assertMissing(() -> service.removeSide(SIDE_ID, OWNER), "game-side", SIDE_ID);
            assertMissing(() -> service.removeSide(11L, OWNER), "game-side", 11L);
        }

        @Test
        void onlyOneself_isLeavingOrAdding_askedBehindTheLock() {
            service.removeAthletes(GAME_ID, Set.of(ATHLETE_ID), ATHLETE);

            InOrder order = inOrder(gameWriteGate, gameActions, gameAthleteRepository, gameEventPublisher);
            order.verify(gameWriteGate).lockForWrite(GAME_ID);
            order.verify(gameActions)
                    .require(
                            eq(Set.of(
                                    GameQuestion.ofGame(GAME_ID, GameAction.LEAVE),
                                    ADDING,
                                    GameQuestion.declining(GAME_ID))),
                            lockOf(game),
                            eq(ATHLETE));
            order.verify(gameAthleteRepository).deleteAllByIdInBatch(Set.of(ATHLETE_ID));
            order.verify(gameEventPublisher).pushGameChanged(GAME_ID);
        }

        @Test
        void whenNobodyIsLeftToRemove_nothingIsPublished() {
            when(gameAthleteRepository.findRosterRowsInGame(GAME_ID, Set.of(ATHLETE_ID)))
                    .thenReturn(List.of());

            service.removeAthletes(GAME_ID, Set.of(ATHLETE_ID), OWNER);

            assertNothingRemoved();
        }

        @Test
        void aPlannedGame_keepsNoRecordOfWhoLeft() {
            service.removeAthletes(GAME_ID, Set.of(ATHLETE_ID), OWNER);
            service.removeSide(SIDE_ID, OWNER);

            verifyNoInteractions(recordedGameAthletes);
            verify(gameAthleteRepository, never()).findUserIdsByGameId(any());
        }

        @Test
        void aRecordedGame_tellsWhoLeft_afterTheWrite() {
            game.setResultRecordedAt(Instant.parse("2025-06-01T14:00:00Z"));
            when(gameAthleteRepository.findUserIdsByGameId(GAME_ID))
                    .thenReturn(Set.of(OWNER_ID, ATHLETE_USER_ID), Set.of(OWNER_ID), Set.of(OWNER_ID), Set.of());

            service.removeAthletes(GAME_ID, Set.of(ATHLETE_ID), OWNER);
            service.removeSide(SIDE_ID, OWNER);

            InOrder order = inOrder(gameAthleteRepository, gameSideRepository, recordedGameAthletes);
            order.verify(gameAthleteRepository).deleteAllByIdInBatch(Set.of(ATHLETE_ID));
            order.verify(gameSideRepository).flush();
            order.verify(recordedGameAthletes).left(game, Set.of(ATHLETE_USER_ID), OWNER_ID);
            order.verify(gameSideRepository).delete(side);
            order.verify(gameSideRepository).flush();
            order.verify(recordedGameAthletes).left(game, Set.of(OWNER_ID), OWNER_ID);
        }

        @Test
        void aGuestWhoGoes_isNobodyWhoLeft() {
            game.setResultRecordedAt(Instant.parse("2025-06-01T14:00:00Z"));
            when(gameAthleteRepository.findRosterRowsInGame(GAME_ID, Set.of(ATHLETE_ID)))
                    .thenReturn(List.of(place(ATHLETE_ID, null)));
            when(gameAthleteRepository.findUserIdsByGameId(GAME_ID)).thenReturn(Set.of(OWNER_ID));

            service.removeAthletes(GAME_ID, Set.of(ATHLETE_ID), OWNER);

            verify(gameAthleteRepository).deleteAllByIdInBatch(Set.of(ATHLETE_ID));
            verifyNoInteractions(recordedGameAthletes);
        }

        private void assertNothingRemoved() {
            verify(gameSideRepository, never()).delete(any());
            verify(gameSideRepository, never()).deleteAllByIdInBatch(any());
            verify(gameAthleteRepository, never()).deleteAllByIdInBatch(any());
            verifyNoInteractions(gameEventPublisher, recordedGameAthletes);
        }
    }

    @Test
    void selfRemovedUserIds_areThoseForTheViewer_orForNobodyWithoutAPrincipal() {
        when(recordedGameAthletes.selfRemovedVisibleTo(Set.of(4L), OWNER_ID)).thenReturn(Map.of(4L, List.of(9L)));

        assertThat(service.getSelfRemovedUserIds(Set.of(4L), OWNER)).isEqualTo(Map.of(4L, List.of(9L)));
        service.getSelfRemovedUserIds(Set.of(4L), null);

        verify(recordedGameAthletes).selfRemovedVisibleTo(Set.of(4L), null);
    }

    private void permit(boolean allowed) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(answer(allowed));
    }

    private static Map<PlaygroundResourceAction, Boolean> answer(boolean allowed) {
        return Map.of(
                PlaygroundResourceAction.ADD_USER,
                allowed,
                PlaygroundResourceAction.REMOVE_USER,
                allowed,
                PlaygroundResourceAction.DELETE,
                allowed);
    }

    private static void assertDenied(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
    }

    private static void assertMissing(ThrowingCallable call, String resourceName, Long id) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResourceNotFoundException.class, e -> {
            assertThat(e.getResourceName()).isEqualTo(resourceName);
            assertThat(e.getFieldValue()).isEqualTo(id);
        });
    }

    private static SideRosterRow place(Long id, Long userId) {
        return new RosterRow(SIDE_ID, id, userId, null, null);
    }

    private record RosterRow(
            Long getSideId, Long getAthleteId, Long getUserId, Long getLeagueTeamId, Long getBroughtByUserId)
            implements SideRosterRow {}

    private record AuthRow(
            Long getId,
            GameStatus getGameStatus,
            GameVisibility getAudience,
            Long getLeagueId,
            Long getGroupId,
            Instant getResultRecordedAt,
            String getShareToken)
            implements GameAuthRow {

        AuthRow(Long id) {
            this(id, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, null, null, null);
        }
    }
}
