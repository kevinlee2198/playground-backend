package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.lockOf;
import static com.wilton.playground.core.service.GameParentLocks.locked;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameAthleteUserIdResolver;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.AddAthleteRequest;
import com.wilton.playground.core.service.dto.AddSideRequest;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.time.Instant;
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

class UserRosterCommandsImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long OWNER_ID = 100L;
    private static final Long OTHER_ID = 60L;
    private static final Long GAME_ID = 1L;
    private static final Long SIDE_ID = 10L;
    private static final UUID REQUEST_ID = UUID.randomUUID();
    private static final Instant RECORDED_AT = Instant.parse("2026-12-01T18:00:00Z");

    @Mock
    private GameSideService gameSideService;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameSideRepository gameSideRepository;

    @Mock
    private GameAthleteRepository gameAthleteRepository;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameAthleteUserIdResolver gameAthleteUserIdResolver;

    @Mock
    private PermissionService permissionService;

    @Mock
    private FollowService followService;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private RecordedGameAthletes recordedGameAthletes;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private GameAnswers gameAnswers;

    @Mock
    private GameActions gameActions;

    private UserRosterCommands commands;

    private final PlaygroundPrincipal principal = TestConstants.principal(CALLER_ID);
    private final Game game = new Game();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        commands = new UserRosterCommandsImpl(
                gameSideService,
                gameWriteGate,
                gameSideRepository,
                gameAthleteRepository,
                new SidePermissions(
                        gameRepository,
                        gameAthleteRepository,
                        gameOwnershipResolver,
                        gameAthleteUserIdResolver,
                        new GamePermissionPrincipals(_ -> TestConstants.NO_COMMUNITIES, mock()),
                        permissionService),
                followService,
                recordedGameAthletes,
                new GameSides(gameSideRepository, gameAthleteRepository, gameMetadataService),
                playgroundUserRepository,
                gameAnswers,
                gameActions,
                mock());

        game.setId(GAME_ID);
        TennisGameMetadata doubles = new TennisGameMetadata();
        doubles.setFormat(TennisFormat.DOUBLES);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(doubles);
        when(gameRepository.findAuthRowsByIdIn(List.of(GAME_ID))).thenReturn(List.of(new AuthRow(GAME_ID)));
        when(gameOwnershipResolver.resolve(GAME_ID)).thenReturn(new GameOwnership(OWNER_ID, List.of()));
        when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(game)));
        when(playgroundUserRepository.findIdsByIdIn(anyCollection()))
                .thenAnswer(invocation -> Set.copyOf(invocation.getArgument(0)));
        permit(true);
    }

    @Nested
    class WhoMayAsk {

        @Test
        void aCallerWithoutTheRight_waitsForNoLock_andLearnsNothingAboutTheAccount() {
            permit(false);

            for (ThrowingCallable call : bothWithTheOther()) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }

            verifyNoInteractions(gameWriteGate, playgroundUserRepository, followService, gameSideService);
        }

        @Test
        void whoOnlyMakesTheTeams_learnsNothingAboutAnAccountThatDoesNotPlay() {
            when(gameAthleteRepository.findUserIdsByGameId(GAME_ID)).thenReturn(Set.of(CALLER_ID));
            doThrow(new AccessDeniedException("no"))
                    .when(gameActions)
                    .require(
                            eq(Set.of(GameQuestion.ofGame(GAME_ID, GameAction.ADD_PARTICIPANTS))),
                            lockOf(game),
                            eq(principal));

            assertThatThrownBy(() -> commands.addSide(side(OTHER_ID), principal))
                    .isInstanceOf(AccessDeniedException.class);
            commands.addSide(side(CALLER_ID), principal);

            verifyNoInteractions(playgroundUserRepository, followService);
        }

        @Test
        void aGameThatIsGone_isMissing() {
            when(gameRepository.findAuthRowsByIdIn(List.of(GAME_ID))).thenReturn(List.of());
            for (ThrowingCallable call : bothWithTheOther()) {
                assertMissing(call, "game");
            }
            verifyNoInteractions(permissionService, gameWriteGate);
        }

        @Test
        void aGameDeletedWhileWaitingForItsLock_isMissing() {
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.empty());

            for (ThrowingCallable call : bothWithTheOther()) {
                assertMissing(call, "game");
            }
            verifyNoInteractions(gameSideService);
        }
    }

    @Nested
    class WhoCanBeAdded {

        @Test
        void anAccountInABlockWithTheCaller_andAnUnknownOne_areMissingAlike() {
            when(followService.blockedAmong(Set.of(OTHER_ID), Set.of(CALLER_ID)))
                    .thenReturn(Set.of(OTHER_ID));
            for (ThrowingCallable call : bothWithTheOther()) {
                assertMissing(call, "user");
            }

            when(followService.blockedAmong(any(), any())).thenReturn(Set.of());
            when(playgroundUserRepository.findIdsByIdIn(Set.of(OTHER_ID))).thenReturn(Set.of());
            for (ThrowingCallable call : bothWithTheOther()) {
                assertMissing(call, "user");
            }
            verifyNoInteractions(gameSideService);
        }

        @Test
        void theCaller_isNotLookedUp() {
            commands.addAthlete(athlete(CALLER_ID), principal);
            commands.addSide(side(CALLER_ID), principal);

            verifyNoInteractions(playgroundUserRepository, followService);
        }

        @Test
        void aNewSide_takesNobodyFromAnotherSide_andNoMoreThanATeam() {
            when(gameAthleteRepository.findUserIdsOnASide(GAME_ID, Set.of(OTHER_ID)))
                    .thenReturn(Set.of(OTHER_ID));

            assertRefused(() -> commands.addSide(side(OTHER_ID), principal), DuplicateException.class);
            assertRefused(() -> commands.addSide(side(61L, 62L, 63L), principal), SizeException.class);
        }

        @Test
        void aRequestThatWasMadeBefore_addsNobody() {
            GameSide first = new GameSide();
            when(gameSideRepository.findByGame_IdAndRequestId(GAME_ID, REQUEST_ID))
                    .thenReturn(Optional.of(first));
            when(gameAthleteRepository.findByGame_IdAndRequestId(GAME_ID, REQUEST_ID))
                    .thenReturn(Optional.of(new GameAthlete(first, Person.ofAccount(OTHER_ID))));

            assertThat(commands.addSide(side(OTHER_ID), principal)).isSameAs(first);
            assertThat(commands.addAthlete(athlete(OTHER_ID), principal)).isSameAs(first);
            verifyNoInteractions(gameSideService, playgroundUserRepository);
        }
    }

    @Nested
    class ARecordedGame {

        @BeforeEach
        void recorded() {
            game.setResultRecordedAt(RECORDED_AT);
        }

        @Test
        void whoTookThemselvesOff_isAddedByNobodyElse() {
            when(recordedGameAthletes.selfRemoved(GAME_ID, Set.of(OTHER_ID))).thenReturn(Set.of(OTHER_ID));

            for (ThrowingCallable call : bothWithTheOther()) {
                assertRefused(call, WrongStateException.class);
            }
        }

        @Test
        void theRulesOfARecordedGame_areThoseOfTheLockedOne() {
            GameAuthRow readBeforeItWasRecorded = new AuthRow(GAME_ID);
            assertThat(readBeforeItWasRecorded.getResultRecordedAt()).isNull();

            commands.addAthlete(athlete(OTHER_ID), principal);

            verify(recordedGameAthletes).selfRemoved(GAME_ID, Set.of(OTHER_ID));
        }

        @Test
        void whoJoined_isToldApartAfterTheWrite() {
            when(gameAthleteRepository.findUserIdsByGameId(GAME_ID))
                    .thenReturn(Set.of(50L), Set.of(50L), Set.of(50L), Set.of(50L, CALLER_ID, OTHER_ID));
            AddSideRequest request = side(CALLER_ID, OTHER_ID);

            commands.addSide(request, principal);

            InOrder order = inOrder(gameSideService, gameSideRepository, recordedGameAthletes);
            order.verify(gameSideService).addSide(lockOf(game), eq(request), eq(principal));
            order.verify(gameSideRepository).flush();
            order.verify(recordedGameAthletes).rejoined(GAME_ID, CALLER_ID);
            order.verify(recordedGameAthletes).added(GAME_ID, Set.of(CALLER_ID, OTHER_ID), CALLER_ID);
        }

        @Test
        void aGuest_joinsWithoutAnAccount() {
            AddAthleteRequest guest =
                    new AddAthleteRequest(REQUEST_ID, GAME_ID, SIDE_ID, null, "Dave", null, null, null);

            commands.addAthlete(guest, principal);

            verify(gameSideService).addAthlete(lockOf(game), eq(guest), isNull(), eq(principal));
            verify(recordedGameAthletes, never()).rejoined(any(), any());
            verify(recordedGameAthletes).added(GAME_ID, Set.of(), CALLER_ID);
            verifyNoInteractions(playgroundUserRepository, followService);
        }
    }

    @Test
    void aPlannedGame_keepsNoRecordOfWhoJoined() {
        commands.addAthlete(athlete(CALLER_ID), principal);
        commands.addSide(side(OTHER_ID), principal);

        verifyNoInteractions(recordedGameAthletes);
    }

    private List<ThrowingCallable> bothWithTheOther() {
        return List.of(
                () -> commands.addAthlete(athlete(OTHER_ID), principal),
                () -> commands.addSide(side(OTHER_ID), principal));
    }

    private static AddAthleteRequest athlete(Long userId) {
        return new AddAthleteRequest(REQUEST_ID, GAME_ID, SIDE_ID, userId, null, null, null, null);
    }

    private static AddSideRequest side(Long... userIds) {
        return new AddSideRequest(REQUEST_ID, GAME_ID, "Home", null, Set.of(userIds), null);
    }

    private void permit(boolean allowed) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(
                        PlaygroundResourceAction.ADD_USER,
                        allowed,
                        PlaygroundResourceAction.CREATE,
                        allowed,
                        PlaygroundResourceAction.MANAGE_SIDES,
                        allowed));
    }

    private static void assertMissing(ThrowingCallable call, String resourceName) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(
                        ResourceNotFoundException.class,
                        e -> assertThat(e.getResourceName()).isEqualTo(resourceName));
    }

    private void assertRefused(ThrowingCallable call, Class<? extends RuntimeException> refusal) {
        assertThatThrownBy(call).isInstanceOf(refusal);
        verifyNoInteractions(gameSideService);
    }

    private record AuthRow(
            Long getId,
            boolean getResultConfirmed,
            GameVisibility getAudience,
            Long getLeagueId,
            Long getGroupId,
            Instant getResultRecordedAt,
            String getShareToken)
            implements GameAuthRow {

        AuthRow(Long id) {
            this(id, false, GameVisibility.PUBLIC, null, null, null, null);
        }
    }
}
