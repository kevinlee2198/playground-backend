package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.locked;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.common.exception.FullException;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideRosterRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;

class UserRosterCommandsImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long EDITOR_ID = 8L;
    private static final Long GAME_ID = 1L;
    private static final Long LEAGUE_GAME_ID = 2L;
    private static final Long LEAGUE_ID = 40L;
    private static final Long OWNER_ID = 100L;
    private static final Long LEAGUE_GAME_OWNER_ID = 200L;
    private static final Long TEAM_ID = 10L;
    private static final Long LEAGUE_TEAM_ID = 11L;
    private static final Long VANISHED_GAME_ID = 3L;
    private static final Long VANISHED_GAME_TEAM_ID = 12L;
    private static final Long RECORDED_GAME_ID = 4L;
    private static final Long RECORDED_SINGLES_ID = 5L;
    private static final Long SINGLES_ID = 6L;
    private static final Long RECORDED_TEAM_1 = 13L;
    private static final Long RECORDED_TEAM_2 = 14L;
    private static final Instant RECORDED_AT = Instant.parse("2026-12-01T18:00:00Z");

    private static final String TEAM_INSTANCE = "team-instance";
    private static final String GAME_SIDE = "game_side";

    @Mock
    private GameParticipantService gameParticipantService;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameSideRepository gameSideRepository;

    @Mock
    private GameAthleteRepository gameAthleteRepository;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameInviteeResolver gameInviteeResolver;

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
    private GameActions gameActions;

    private UserRosterCommands commands;
    private GameMetadataEntity metadata = basketball();

    private final PlaygroundPrincipal principal = TestConstants.principal(CALLER_ID);
    private final Map<Long, GameAuthRow> games = new HashMap<>();
    private final List<SideRosterRow> rosterRows = new ArrayList<>();
    private final List<PermissionResource> checked = new ArrayList<>();
    private final Set<Long> missingAccounts = new HashSet<>();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        commands = new UserRosterCommandsImpl(
                gameParticipantService,
                gameRepository,
                gameWriteGate,
                gameSideRepository,
                gameAthleteRepository,
                gameOwnershipResolver,
                gameInviteeResolver,
                new GamePermissionPrincipals(userId -> new GroupAccess(Set.of(), Set.of()), userId -> Set.of()),
                permissionService,
                followService,
                recordedGameAthletes,
                gameMetadataService,
                playgroundUserRepository,
                gameActions);

        games.put(GAME_ID, new AuthRow(GAME_ID, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, null, null));
        games.put(SINGLES_ID, new AuthRow(SINGLES_ID, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, null, null));
        games.put(
                LEAGUE_GAME_ID,
                new AuthRow(LEAGUE_GAME_ID, GameStatus.SCHEDULED, GameVisibility.PUBLIC, LEAGUE_ID, null, null));
        games.put(
                RECORDED_GAME_ID,
                new AuthRow(RECORDED_GAME_ID, GameStatus.COMPLETE, GameVisibility.PRIVATE, null, null, RECORDED_AT));
        games.put(
                RECORDED_SINGLES_ID,
                new AuthRow(RECORDED_SINGLES_ID, GameStatus.COMPLETE, GameVisibility.PRIVATE, null, null, RECORDED_AT));
        rosterRows.add(new RosterRow(TEAM_ID, GAME_ID, 50L));
        rosterRows.add(new RosterRow(TEAM_ID, GAME_ID, 51L));
        rosterRows.add(new RosterRow(LEAGUE_TEAM_ID, LEAGUE_GAME_ID, null));
        rosterRows.add(new RosterRow(RECORDED_TEAM_1, RECORDED_GAME_ID, null));
        rosterRows.add(new RosterRow(RECORDED_TEAM_2, RECORDED_GAME_ID, null));

        when(gameRepository.findAuthRowsByIdIn(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return ids.stream().map(games::get).filter(Objects::nonNull).toList();
        });
        when(gameWriteGate.lockForWrite(anyLong()))
                .thenAnswer(invocation -> Optional.ofNullable(games.get(invocation.<Long>getArgument(0)))
                        .map(row -> locked(gameOf(row))));
        when(gameSideRepository.findRosterRowsByIdIn(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return rosterRows.stream()
                    .filter(row -> ids.contains(row.getSideId()))
                    .toList();
        });
        when(gameSideRepository.findRosterRowsByGameId(anyLong())).thenAnswer(invocation -> {
            Long gameId = invocation.getArgument(0);
            return rosterRows.stream()
                    .filter(row -> gameId.equals(row.getGameId()))
                    .toList();
        });
        when(gameMetadataService.getGameMetadata(any())).thenAnswer(invocation -> {
            Long gameId = invocation.<Game>getArgument(0).getId();
            return Set.of(SINGLES_ID, RECORDED_SINGLES_ID).contains(gameId) ? tennis(TennisFormat.SINGLES) : metadata;
        });
        when(playgroundUserRepository.findIdsByIdIn(anyCollection())).thenAnswer(invocation -> {
            Set<Long> existing = new HashSet<>(invocation.<Collection<Long>>getArgument(0));
            existing.removeAll(missingAccounts);
            return existing;
        });
        when(gameOwnershipResolver.resolve(GAME_ID)).thenReturn(new GameOwnership(OWNER_ID, List.of()));
        when(gameOwnershipResolver.resolve(SINGLES_ID)).thenReturn(new GameOwnership(OWNER_ID, List.of()));
        when(gameOwnershipResolver.resolve(LEAGUE_GAME_ID))
                .thenReturn(new GameOwnership(LEAGUE_GAME_OWNER_ID, List.of()));
        when(gameOwnershipResolver.resolve(RECORDED_GAME_ID)).thenReturn(new GameOwnership(CALLER_ID, List.of()));
        when(gameOwnershipResolver.resolve(RECORDED_SINGLES_ID)).thenReturn(new GameOwnership(CALLER_ID, List.of()));
        when(gameInviteeResolver.resolve(any())).thenReturn(new GameInvitees(List.of(), List.of()));
    }

    @Nested
    class AuthorizeFirst {

        @Test
        void denied_addIndividualParticipant_throwsAccessDenied_andTouchesNoLockOrWriter() {
            stubPermission(PlaygroundResourceAction.ADD_USER, false);

            assertDenied(
                    () -> commands.addIndividualParticipant(individualRequest(SINGLES_ID, 60L), principal),
                    "User cannot ADD_USER on game_side");
        }

        @Test
        void denied_createTeamInstance_throwsAccessDenied_andTouchesNoLockOrWriter() {
            stubPermission(PlaygroundResourceAction.CREATE, false);
            when(gameSideRepository.findByGame_IdAndRequestId(any(), any())).thenReturn(Optional.of(new GameSide()));

            assertDenied(
                    () -> commands.createTeamInstance(teamRequest(GAME_ID, Set.of(60L)), principal),
                    "User cannot CREATE on game_side");
        }

        @Test
        void denied_addUserToTeamInstance_throwsAccessDenied_andTouchesNoLockOrWriter() {
            stubPermission(PlaygroundResourceAction.ADD_USER, false);

            assertDenied(
                    () -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal), "User cannot ADD_USER on game_side");
        }

        @Test
        void addUserToTeamInstance_sendsTheTargetAndTheCurrentRoster() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(TEAM_ID, 60L, principal);

            assertThat(checked).singleElement().satisfies(resource -> {
                assertThat(resource.getKind()).isEqualTo(GAME_SIDE);
                assertThat(resource.getId()).isEqualTo("10");
                assertThat(stringListAttribute(resource, "side_member_ids")).containsExactlyInAnyOrder("50", "51");
                assertThat(stringAttribute(resource, "game_owner_id")).isEqualTo("100");
                assertThat(stringAttribute(resource, "target_user_id")).isEqualTo("60");
            });
            verify(gameParticipantService).addUserToTeamInstance(TEAM_ID, 60L, principal);
        }

        @Test
        void addUserToTeamInstance_emptyTeam_sendsAnEmptyRoster() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(LEAGUE_TEAM_ID, 60L, principal);

            assertThat(checked)
                    .singleElement()
                    .satisfies(resource -> assertThat(stringListAttribute(resource, "side_member_ids"))
                            .isEmpty());
        }

        @Test
        void addIndividualParticipant_sendsTheirId_andReturnsTheNewPlace() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            CreateIndividualParticipantRequest request = individualRequest(SINGLES_ID, 60L);
            GameSide created = new GameSide();
            when(gameParticipantService.createIndividualParticipant(lockOn(SINGLES_ID), eq(60L), eq(principal)))
                    .thenReturn(created);

            assertThat(commands.addIndividualParticipant(request, principal)).isSameAs(created);

            assertThat(checked).singleElement().satisfies(resource -> {
                assertThat(resource.getKind()).isEqualTo(GAME_SIDE);
                assertThat(resource.getId()).isNull();
                assertThat(stringListAttribute(resource, "side_member_ids")).isEmpty();
                assertThat(stringAttribute(resource, "target_user_id")).isEqualTo("60");
            });
        }

        @Test
        void teamWhoseGameVanished_addUser_throwsTeamInstanceNotFound() {
            rosterRows.add(new RosterRow(VANISHED_GAME_TEAM_ID, VANISHED_GAME_ID, 52L));

            assertNotFound(
                    () -> commands.addUserToTeamInstance(VANISHED_GAME_TEAM_ID, 60L, principal),
                    TEAM_INSTANCE,
                    VANISHED_GAME_TEAM_ID);
            verifyNoInteractions(permissionService, gameParticipantService);
        }

        @Test
        void gameDeletedBeforeItsOwnerIsRead_isNotFound() {
            games.put(
                    VANISHED_GAME_ID,
                    new AuthRow(VANISHED_GAME_ID, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, null, null));
            rosterRows.add(new RosterRow(VANISHED_GAME_TEAM_ID, VANISHED_GAME_ID, 52L));
            when(gameOwnershipResolver.resolve(VANISHED_GAME_ID)).thenReturn(new GameOwnership(null, List.of()));

            assertNotFound(
                    () -> commands.addIndividualParticipant(individualRequest(VANISHED_GAME_ID, 60L), principal),
                    "game",
                    VANISHED_GAME_ID);
            assertNotFound(
                    () -> commands.createTeamInstance(teamRequest(VANISHED_GAME_ID, Set.of(60L)), principal),
                    "game",
                    VANISHED_GAME_ID);
            assertNotFound(
                    () -> commands.addUserToTeamInstance(VANISHED_GAME_TEAM_ID, 60L, principal),
                    TEAM_INSTANCE,
                    VANISHED_GAME_TEAM_ID);
            verifyNoInteractions(permissionService, gameWriteGate, gameParticipantService);
        }

        @Test
        void unknownTeam_throwsTeamInstanceNotFound_unknownGame_throwsGameNotFound() {
            assertNotFound(() -> commands.addUserToTeamInstance(999L, 60L, principal), TEAM_INSTANCE, 999L);
            assertNotFound(
                    () -> commands.addIndividualParticipant(individualRequest(999L, 60L), principal), "game", 999L);
            verifyNoInteractions(permissionService, gameParticipantService);
        }

        @Test
        void createTeamInstance_nullUserIds_isTreatedAsNone() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            CreateTeamInstanceRequest request = teamRequest(GAME_ID, null);

            commands.createTeamInstance(request, principal);

            assertThat(checked).singleElement().satisfies(resource -> {
                assertThat(resource.getKind()).isEqualTo(GAME_SIDE);
                assertThat(resource.getId()).isNull();
                assertThat(resource.getAttributes()).doesNotContainKeys("side_member_ids", "target_user_id");
            });
            verify(gameParticipantService).createTeamInstance(lockOn(GAME_ID), eq(request), eq(principal));
        }
    }

    @Nested
    class Admission {

        @Test
        void ownerAddsAnAccountThatBlocksTheOwner_userNotFound_delegatesNothing() {
            PlaygroundPrincipal owner = TestConstants.principal(OWNER_ID);
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(followService.blockedAmong(Set.of(30L), Set.of(OWNER_ID))).thenReturn(Set.of(30L));

            assertNotAddable(() -> commands.addUserToTeamInstance(TEAM_ID, 30L, owner));
            verify(followService).blockedAmong(Set.of(30L), Set.of(OWNER_ID));
        }

        @Test
        void editorAdds_checksAgainstTheCallerOnly_notTheOwner() {
            PlaygroundPrincipal editor = TestConstants.principal(EDITOR_ID);
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            CreateIndividualParticipantRequest request = individualRequest(SINGLES_ID, 30L);

            commands.addIndividualParticipant(request, editor);

            verify(followService).blockedAmong(Set.of(30L), Set.of(EDITOR_ID));
            verifyNoMoreInteractions(followService);
            verify(gameParticipantService).createIndividualParticipant(lockOn(SINGLES_ID), eq(30L), eq(editor));
        }

        @Test
        void createTeamInstance_oneQueryOverEveryAccountButTheCaller_refusesTheBlockedOne_delegatesNothing() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(followService.blockedAmong(Set.of(31L, 32L), Set.of(CALLER_ID)))
                    .thenReturn(Set.of(32L));
            CreateTeamInstanceRequest request = teamRequest(GAME_ID, Set.of(31L, 32L, CALLER_ID));

            assertNotAddable(() -> commands.createTeamInstance(request, principal));
            verify(followService).blockedAmong(Set.of(31L, 32L), Set.of(CALLER_ID));
            verifyNoMoreInteractions(followService);
        }

        @Test
        void singlesSelfAdd_noBlockQueryInTheCommandsLayer() {
            stubEveryPermission(true);
            CreateIndividualParticipantRequest request = individualRequest(SINGLES_ID, CALLER_ID);

            commands.addIndividualParticipant(request, principal);

            verifyNoInteractions(followService);
            verify(gameParticipantService)
                    .createIndividualParticipant(lockOn(SINGLES_ID), eq(CALLER_ID), eq(principal));
        }

        @Test
        void teamSelfAdd_noBlockQueryInTheCommandsLayer() {
            stubEveryPermission(true);

            commands.addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);

            verifyNoInteractions(followService);
            verify(gameParticipantService).addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
        }

        @Test
        void createTeamInstance_selfAdd_runsNoBlockQuery() {
            stubEveryPermission(true);

            commands.createTeamInstance(teamRequest(GAME_ID, Set.of(CALLER_ID)), principal);

            verifyNoInteractions(followService);
        }

        @Test
        void addUser_checksSomeoneAlreadyOnTheTeamToo() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(TEAM_ID, 50L, principal);

            verify(followService).blockedAmong(Set.of(50L), Set.of(CALLER_ID));
            verifyNoMoreInteractions(followService);
        }

        @Test
        void denied_neverQueriesBlocks() {
            stubEveryPermission(false);
            when(followService.blockedAmong(anyCollection(), anyCollection())).thenReturn(Set.of(60L));
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addIndividualParticipant(individualRequest(SINGLES_ID, 60L), principal),
                    () -> commands.createTeamInstance(teamRequest(GAME_ID, Set.of(60L)), principal),
                    () -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verifyNoInteractions(followService, gameParticipantService);
        }

        @Test
        void archivedParent_blockedAccount_refusedBeforeTheReadOnlyGate() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(followService.blockedAmong(Set.of(60L), Set.of(CALLER_ID))).thenReturn(Set.of(60L));
            when(gameParticipantService.addUserToTeamInstance(eq(LEAGUE_TEAM_ID), any(), eq(principal)))
                    .thenThrow(new GameReadOnlyException());

            assertNotAddable(() -> commands.addUserToTeamInstance(LEAGUE_TEAM_ID, 60L, principal));
            assertThatThrownBy(() -> commands.addUserToTeamInstance(LEAGUE_TEAM_ID, 61L, principal))
                    .isInstanceOf(GameReadOnlyException.class);
        }
    }

    @Nested
    class TheOtherKindOfSide {

        @Test
        void aSinglesSide_isNoTeamToAddTo() {
            stubEveryPermission(true);
            rosterRows.add(new RosterRow(20L, SINGLES_ID, 50L));

            for (Long userId : List.of(CALLER_ID, 50L, 60L)) {
                assertNotFound(() -> commands.addUserToTeamInstance(20L, userId, principal), TEAM_INSTANCE, 20L);
            }
            verifyNoInteractions(gameParticipantService);
        }

        @Test
        void aGameOfTeams_hasNoSinglesPlaces_alsoNotForAMemberOfATeam() {
            stubEveryPermission(true);
            when(gameSideRepository.findSideOfUser(GAME_ID, 50L)).thenReturn(Optional.of(new GameSide()));

            for (Long userId : List.of(CALLER_ID, 50L, 60L)) {
                CreateIndividualParticipantRequest request = individualRequest(GAME_ID, userId);
                assertRefused(
                        () -> commands.addIndividualParticipant(request, principal), InvalidRequestException.class);
            }
        }
    }

    @Nested
    class JoiningASecondTeam {

        @Test
        void aPlayerOfTheGame_isAskedForAddingParticipants_afterTheLocks() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(gameSideRepository.findSideOfUser(GAME_ID, CALLER_ID)).thenReturn(Optional.of(new GameSide()));
            doThrow(new AccessDeniedException("refused")).when(gameActions).require(any(), lockOn(GAME_ID), any());

            assertRefused(
                    () -> commands.addUserToTeamInstance(TEAM_ID, CALLER_ID, principal), AccessDeniedException.class);

            InOrder order = inOrder(gameWriteGate, gameSideRepository, gameActions);
            order.verify(gameWriteGate).lockForWrite(GAME_ID);
            order.verify(gameSideRepository).findWithLockById(TEAM_ID);
            order.verify(gameSideRepository).findSideOfUser(GAME_ID, CALLER_ID);
            order.verify(gameActions)
                    .require(
                            eq(Set.of(GameQuestion.ofGame(GAME_ID, Action.ADD_PARTICIPANTS))),
                            lockOn(GAME_ID),
                            eq(principal));
        }

        @Test
        void aFirstTeam_theirOwnTeam_andSomeoneElse_areNotAskedHere() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            commands.addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            for (Long userId : List.of(50L, 60L)) {
                when(gameSideRepository.findSideOfUser(GAME_ID, userId)).thenReturn(Optional.of(new GameSide()));
            }

            commands.addUserToTeamInstance(TEAM_ID, 60L, principal);
            commands.addUserToTeamInstance(TEAM_ID, 50L, TestConstants.principal(50L));

            verifyNoInteractions(gameActions);
        }
    }

    @Nested
    class RecordedGames {

        @Test
        void recordedGame_ownerAddsAnotherAccount_isDelegated_thenAddedWithJoined() {
            stubEveryPermission(true);
            when(gameAthleteRepository.findUserIdsByGameId(RECORDED_GAME_ID))
                    .thenReturn(Set.of(), Set.of(CALLER_ID, 60L));
            when(gameAthleteRepository.findUserIdsByGameId(RECORDED_SINGLES_ID)).thenReturn(Set.of(), Set.of(60L));
            CreateTeamInstanceRequest team = teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID, 60L));

            commands.createTeamInstance(team, principal);
            commands.addIndividualParticipant(individualRequest(RECORDED_SINGLES_ID, 60L), principal);

            InOrder order = inOrder(
                    followService,
                    gameParticipantService,
                    gameSideRepository,
                    gameAthleteRepository,
                    recordedGameAthletes);
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            order.verify(gameParticipantService).createTeamInstance(lockOn(RECORDED_GAME_ID), eq(team), eq(principal));
            order.verify(gameSideRepository).flush();
            order.verify(gameAthleteRepository).findUserIdsByGameId(RECORDED_GAME_ID);
            order.verify(recordedGameAthletes).rejoined(RECORDED_GAME_ID, CALLER_ID);
            order.verify(recordedGameAthletes).added(RECORDED_GAME_ID, Set.of(CALLER_ID, 60L), CALLER_ID);
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            order.verify(gameParticipantService)
                    .createIndividualParticipant(lockOn(RECORDED_SINGLES_ID), eq(60L), eq(principal));
            order.verify(gameSideRepository).flush();
            order.verify(gameAthleteRepository).findUserIdsByGameId(RECORDED_SINGLES_ID);
            order.verify(recordedGameAthletes).added(RECORDED_SINGLES_ID, Set.of(60L), CALLER_ID);
        }

        @Test
        void recordedGame_order_blockBeforeDuplicateBeforeSelfRemoved() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal);

            InOrder order = inOrder(followService, gameSideRepository, recordedGameAthletes, gameParticipantService);
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            order.verify(gameSideRepository).findRosterRowsByGameId(RECORDED_GAME_ID);
            order.verify(recordedGameAthletes).selfRemoved(RECORDED_GAME_ID, Set.of(60L));
            order.verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal);
        }

        @Test
        void plannedGame_addAnotherAccount_noTagNoEvent() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(TEAM_ID, 60L, principal);

            verify(gameParticipantService).addUserToTeamInstance(TEAM_ID, 60L, principal);
            verifyNoInteractions(recordedGameAthletes);
        }

        @Test
        void recordedGame_refusal_noTagNoEvent() {
            stubEveryPermission(true);
            metadata = tennisDoubles();
            putOnRecordedTeam(RECORDED_TEAM_2, 61L);
            putOnRecordedTeam(RECORDED_TEAM_2, 64L);
            when(followService.blockedAmong(Set.of(62L), Set.of(CALLER_ID))).thenReturn(Set.of(62L));
            when(recordedGameAthletes.selfRemoved(RECORDED_GAME_ID, Set.of(63L)))
                    .thenReturn(Set.of(63L));

            assertNotAddable(() -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 62L, principal));
            assertRefused(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 61L, principal), DuplicateException.class);
            assertRefused(() -> commands.addUserToTeamInstance(RECORDED_TEAM_2, 60L, principal), FullException.class);
            assertRefused(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 63L, principal), WrongStateException.class);
            verify(gameAthleteRepository, never()).findUserIdsByGameId(any());
            verify(recordedGameAthletes, never()).added(any(), any(), any());
        }

        @Test
        void recordedGame_ownerNotOnASide_addsThemselvesToOneTeam_isDelegated() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
            assertThat(checked)
                    .singleElement()
                    .satisfies(resource ->
                            assertThat(boolAttribute(resource, "game_recorded")).isTrue());
        }

        @Test
        void recordedGame_selfAddRules_runAfterAuthorization() {
            stubEveryPermission(false);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);
            when(gameSideRepository.countByGame_Id(RECORDED_SINGLES_ID)).thenReturn(2L);
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_2, CALLER_ID, principal),
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID)), principal),
                    () -> commands.addIndividualParticipant(
                            individualRequest(RECORDED_SINGLES_ID, CALLER_ID), principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verify(gameSideRepository, never()).findRosterRowsByGameId(any());
            verify(gameSideRepository, never()).findSideOfUser(any(), any());
            verify(gameSideRepository, never()).countByGame_Id(any());
            verifyNoInteractions(gameParticipantService, recordedGameAthletes);
        }

        @Test
        void recordedGame_unauthorizedCaller_getsForbidden_notUserNotFound() {
            stubEveryPermission(false);
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal),
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(60L)), principal),
                    () -> commands.addIndividualParticipant(individualRequest(RECORDED_SINGLES_ID, 60L), principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verifyNoInteractions(followService, gameParticipantService);
        }

        @Test
        void plannedSingles_full_nobodyCanBeAdded_alsoNotByTheOwner() {
            stubEveryPermission(true);
            when(gameSideRepository.countByGame_Id(SINGLES_ID)).thenReturn(2L);

            assertRefused(
                    () -> commands.addIndividualParticipant(individualRequest(SINGLES_ID, CALLER_ID), principal),
                    FullException.class);
            assertRefused(
                    () -> commands.addIndividualParticipant(individualRequest(SINGLES_ID, 60L), principal),
                    FullException.class);
        }

        @Test
        void plannedGame_unchanged_addIsDelegated() {
            stubEveryPermission(true);
            when(gameSideRepository.countByGame_Id(SINGLES_ID)).thenReturn(1L);
            CreateIndividualParticipantRequest secondRow = individualRequest(SINGLES_ID, CALLER_ID);

            commands.addIndividualParticipant(secondRow, principal);
            commands.addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            commands.addUserToTeamInstance(TEAM_ID, 60L, principal);

            verify(gameParticipantService)
                    .createIndividualParticipant(lockOn(SINGLES_ID), eq(CALLER_ID), eq(principal));
            verify(gameParticipantService).addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            verify(gameParticipantService).addUserToTeamInstance(TEAM_ID, 60L, principal);
            verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            assertThat(checked)
                    .allSatisfy(resource ->
                            assertThat(boolAttribute(resource, "game_recorded")).isFalse());
            verifyNoInteractions(recordedGameAthletes);
        }
    }

    @Nested
    class RecordedAdmission {

        @Test
        void ownerOnTeam1_addsThemselvesToTeam2_duplicatePlayer() {
            stubEveryPermission(true);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);

            assertRefused(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_2, CALLER_ID, principal),
                    DuplicateException.class);
        }

        @Test
        void ownerOnASide_createsATeamWithThemselves_duplicatePlayer() {
            stubEveryPermission(true);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);

            assertRefused(
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID)), principal),
                    DuplicateException.class);
        }

        @Test
        void recordedSingles_full_ownerWithARow_addsThemselvesAgain_getsTheirRow() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            GameSide there = new GameSide();
            when(gameSideRepository.findSideOfUser(RECORDED_SINGLES_ID, CALLER_ID))
                    .thenReturn(Optional.of(there));
            when(gameSideRepository.countByGame_Id(RECORDED_SINGLES_ID)).thenReturn(2L);

            assertThat(commands.addIndividualParticipant(individualRequest(RECORDED_SINGLES_ID, CALLER_ID), principal))
                    .isSameAs(there);
            verifyNoInteractions(gameParticipantService, recordedGameAthletes);
        }

        @Test
        void recordedDoubles_accountOnTheOtherSide_addedToAFullSide_duplicatePlayerBeforeFull() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            metadata = tennisDoubles();
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);
            putOnRecordedTeam(RECORDED_TEAM_2, 60L);
            putOnRecordedTeam(RECORDED_TEAM_2, 61L);

            assertRefused(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_2, CALLER_ID, principal),
                    DuplicateException.class);
        }

        @Test
        void recordedSingles_twoRows_ownerAddsThemselves_full() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(gameSideRepository.countByGame_Id(RECORDED_SINGLES_ID)).thenReturn(2L);

            assertRefused(
                    () -> commands.addIndividualParticipant(
                            individualRequest(RECORDED_SINGLES_ID, CALLER_ID), principal),
                    FullException.class);
        }

        @Test
        void newTeamWithUnknownAccounts_userNotFound_noTagNoEvent() {
            stubEveryPermission(true);
            missingAccounts.addAll(Set.of(62L, 60L));
            CreateTeamInstanceRequest request = teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID, 60L, 61L, 62L));

            assertNotAddable(() -> commands.createTeamInstance(request, principal));
            verify(playgroundUserRepository).findIdsByIdIn(Set.of(60L, 61L, 62L));
            verify(gameSideRepository, never()).findRosterRowsByGameId(any());
            verifyNoInteractions(recordedGameAthletes);
        }

        @Test
        void unknownAccountCheck_runsAfterAuthorizationAndTheLock_beforeDuplicates() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            CreateTeamInstanceRequest request = teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID, 60L));

            commands.createTeamInstance(request, principal);

            InOrder order = inOrder(
                    permissionService,
                    gameWriteGate,
                    playgroundUserRepository,
                    gameSideRepository,
                    gameParticipantService);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameWriteGate).lockForWrite(RECORDED_GAME_ID);
            order.verify(playgroundUserRepository).findIdsByIdIn(Set.of(60L));
            order.verify(gameSideRepository).findRosterRowsByGameId(RECORDED_GAME_ID);
            order.verify(gameParticipantService)
                    .createTeamInstance(lockOn(RECORDED_GAME_ID), eq(request), eq(principal));
        }

        @Test
        void unauthorizedCaller_withAnUnknownAccount_forbidden_noAccountLookup() {
            stubEveryPermission(false);
            missingAccounts.add(60L);
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal),
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(60L)), principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verifyNoInteractions(playgroundUserRepository, gameParticipantService);
        }

        @Test
        void onlyTheCaller_noAccountLookup_isDelegated() {
            stubEveryPermission(true);
            CreateTeamInstanceRequest callersTeam = teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID));

            commands.createTeamInstance(callersTeam, principal);

            verifyNoInteractions(playgroundUserRepository);
            verify(gameParticipantService).createTeamInstance(lockOn(RECORDED_GAME_ID), eq(callersTeam), eq(principal));
        }

        @Test
        void plannedGame_unknownAccount_isRefusedLikeABlockedOne() {
            stubEveryPermission(true);
            missingAccounts.add(60L);
            CreateTeamInstanceRequest team = teamRequest(GAME_ID, Set.of(60L));

            assertNotAddable(() -> commands.createTeamInstance(team, principal));
        }

        @Test
        void addingAnUnknownAccount_plannedOrRecorded_userNotFound() {
            stubEveryPermission(true);
            missingAccounts.add(60L);

            for (Long teamId : List.of(TEAM_ID, RECORDED_TEAM_1)) {
                assertNotAddable(() -> commands.addUserToTeamInstance(teamId, 60L, principal));
            }
            for (Long gameId : List.of(GAME_ID, RECORDED_SINGLES_ID)) {
                assertNotAddable(() -> commands.addIndividualParticipant(individualRequest(gameId, 60L), principal));
            }
        }

        @Test
        void recordedSingles_oneRowAfterADelete_ownerAddsThemselves_isDelegated() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(gameSideRepository.countByGame_Id(RECORDED_SINGLES_ID)).thenReturn(1L);
            CreateIndividualParticipantRequest request = individualRequest(RECORDED_SINGLES_ID, CALLER_ID);

            commands.addIndividualParticipant(request, principal);

            verify(gameParticipantService)
                    .createIndividualParticipant(lockOn(RECORDED_SINGLES_ID), eq(CALLER_ID), eq(principal));
        }

        @Test
        void addUserToTeamInstance_alreadyOnThatTeam_isNotADuplicate() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
        }

        @Test
        void addUser_overTheDoublesCap_full_noTagNoNotification() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            metadata = tennisDoubles();
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);
            putOnRecordedTeam(RECORDED_TEAM_1, 60L);

            assertRefused(() -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 61L, principal), FullException.class);
            verifyNoInteractions(recordedGameAthletes);
        }

        @Test
        void recordedDoubles_oneAccountAndOneGuest_addAnother_full() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            metadata = tennisDoubles();
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);
            rosterRows.add(new RosterRow(RECORDED_TEAM_1, RECORDED_GAME_ID, 900L, null));

            assertRefused(() -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal), FullException.class);
        }

        @Test
        void recordedDoubles_newTeamOfThree_sizeExceeded() {
            stubEveryPermission(true);
            metadata = tennisDoubles();

            assertRefused(
                    () -> commands.createTeamInstance(
                            teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID, 60L, 61L)), principal),
                    SizeException.class);
        }

        @Test
        void recordedBasketball_noCap_rosterOfSix_isDelegated() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            for (Long userId : List.of(60L, 61L, 62L, 63L, 64L)) {
                putOnRecordedTeam(RECORDED_TEAM_1, userId);
            }

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
        }

        @Test
        void editorAddsTheSelfRemovedOwner_playerLeftGame() {
            PlaygroundPrincipal editor = TestConstants.principal(EDITOR_ID);
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(recordedGameAthletes.selfRemoved(RECORDED_GAME_ID, Set.of(CALLER_ID)))
                    .thenReturn(Set.of(CALLER_ID));

            assertRefused(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, editor),
                    WrongStateException.class);
            verify(followService).blockedAmong(Set.of(CALLER_ID), Set.of(EDITOR_ID));
        }

        @Test
        void createTeamInstance_withASelfRemovedAccount_playerLeftGame() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(recordedGameAthletes.selfRemoved(RECORDED_GAME_ID, Set.of(60L, 61L)))
                    .thenReturn(Set.of(61L));

            assertRefused(
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(60L, 61L)), principal),
                    WrongStateException.class);
        }

        @Test
        void addIndividualParticipant_selfRemovedAccount_playerLeftGame() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(recordedGameAthletes.selfRemoved(RECORDED_SINGLES_ID, Set.of(60L)))
                    .thenReturn(Set.of(60L));

            assertRefused(
                    () -> commands.addIndividualParticipant(individualRequest(RECORDED_SINGLES_ID, 60L), principal),
                    WrongStateException.class);
        }

        @Test
        void selfRemovedCaller_addsThemselves_isDelegated_thenRejoined() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(recordedGameAthletes.selfRemoved(eq(RECORDED_GAME_ID), any()))
                    .thenAnswer(invocation -> invocation.getArgument(1));
            when(gameAthleteRepository.findUserIdsByGameId(RECORDED_GAME_ID)).thenReturn(Set.of(), Set.of(CALLER_ID));

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            InOrder order = inOrder(gameParticipantService, recordedGameAthletes);
            order.verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
            order.verify(recordedGameAthletes).rejoined(RECORDED_GAME_ID, CALLER_ID);
        }

        @Test
        void unauthorizedCaller_targetingASelfRemovedAccount_forbidden_noLock_noLookup() {
            stubEveryPermission(false);
            when(recordedGameAthletes.selfRemoved(any(), any())).thenReturn(Set.of(60L));
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal),
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(60L)), principal),
                    () -> commands.addIndividualParticipant(individualRequest(RECORDED_SINGLES_ID, 60L), principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verifyNoInteractions(gameWriteGate, recordedGameAthletes, followService, gameParticipantService);
        }

        @Test
        void recordedRules_readUnderTheLock() {
            PlaygroundPrincipal editor = TestConstants.principal(EDITOR_ID);
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            metadata = tennisDoubles();

            commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, editor);

            InOrder order = inOrder(gameWriteGate, followService, gameSideRepository, recordedGameAthletes);
            order.verify(gameWriteGate).lockForWrite(RECORDED_GAME_ID);
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(EDITOR_ID));
            order.verify(gameSideRepository).findRosterRowsByGameId(RECORDED_GAME_ID);
            order.verify(recordedGameAthletes).selfRemoved(RECORDED_GAME_ID, Set.of(60L));
        }
    }

    @Nested
    class Joined {

        @Test
        void recordedGame_callerJoined_rejoinedAfterTheWrite() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(gameAthleteRepository.findUserIdsByGameId(RECORDED_GAME_ID)).thenReturn(Set.of(), Set.of(CALLER_ID));

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            InOrder order =
                    inOrder(gameAthleteRepository, gameParticipantService, gameSideRepository, recordedGameAthletes);
            order.verify(gameAthleteRepository).findUserIdsByGameId(RECORDED_GAME_ID);
            order.verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
            order.verify(gameSideRepository).flush();
            order.verify(gameAthleteRepository).findUserIdsByGameId(RECORDED_GAME_ID);
            order.verify(recordedGameAthletes).rejoined(RECORDED_GAME_ID, CALLER_ID);
        }

        @ParameterizedTest
        @EnumSource(AddPath.class)
        void recordedGame_callerJoinedThroughEveryAddPath_rejoinedAfterTheWrite(AddPath path) {
            stubEveryPermission(true);
            when(gameSideRepository.countByGame_Id(RECORDED_SINGLES_ID)).thenReturn(1L);
            when(gameAthleteRepository.findUserIdsByGameId(path.gameId)).thenReturn(Set.of(), Set.of(CALLER_ID));

            path.add(commands, principal);

            InOrder order =
                    inOrder(gameAthleteRepository, gameParticipantService, gameSideRepository, recordedGameAthletes);
            order.verify(gameAthleteRepository).findUserIdsByGameId(path.gameId);
            path.write(order.verify(gameParticipantService), principal);
            order.verify(gameSideRepository).flush();
            order.verify(gameAthleteRepository).findUserIdsByGameId(path.gameId);
            order.verify(recordedGameAthletes).rejoined(path.gameId, CALLER_ID);
        }

        enum AddPath {
            ADD_INDIVIDUAL_PARTICIPANT(RECORDED_SINGLES_ID) {
                @Override
                void add(UserRosterCommands commands, PlaygroundPrincipal principal) {
                    commands.addIndividualParticipant(individualRequest(RECORDED_SINGLES_ID, CALLER_ID), principal);
                }

                @Override
                void write(GameParticipantService service, PlaygroundPrincipal principal) {
                    service.createIndividualParticipant(any(), any(), eq(principal));
                }
            },
            CREATE_TEAM_INSTANCE(RECORDED_GAME_ID) {
                @Override
                void add(UserRosterCommands commands, PlaygroundPrincipal principal) {
                    commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID)), principal);
                }

                @Override
                void write(GameParticipantService service, PlaygroundPrincipal principal) {
                    service.createTeamInstance(any(), any(), eq(principal));
                }
            },
            ADD_USER_TO_TEAM_INSTANCE(RECORDED_GAME_ID) {
                @Override
                void add(UserRosterCommands commands, PlaygroundPrincipal principal) {
                    commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
                }

                @Override
                void write(GameParticipantService service, PlaygroundPrincipal principal) {
                    service.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
                }
            };

            private final Long gameId;

            AddPath(Long gameId) {
                this.gameId = gameId;
            }

            abstract void add(UserRosterCommands commands, PlaygroundPrincipal principal);

            abstract void write(GameParticipantService service, PlaygroundPrincipal principal);
        }

        @Test
        void recordedGame_callerRequestedButNotWritten_rejoinedNotCalled() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(gameAthleteRepository.findUserIdsByGameId(RECORDED_GAME_ID)).thenReturn(Set.of(), Set.of());

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
            verify(gameAthleteRepository, times(2)).findUserIdsByGameId(RECORDED_GAME_ID);
            verify(recordedGameAthletes, never()).rejoined(any(), any());
        }

        @Test
        void recordedGame_callerAddsOnlyThemselves_addedGetsNothing() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(gameAthleteRepository.findUserIdsByGameId(RECORDED_GAME_ID))
                    .thenReturn(Set.of(60L), Set.of(60L, CALLER_ID));

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            verify(recordedGameAthletes).added(RECORDED_GAME_ID, Set.of(CALLER_ID), CALLER_ID);
            verify(followService, never()).blockedAmong(any(), any());
        }

        @Test
        void recordedGame_requestedButNotWritten_notAdded() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(gameAthleteRepository.findUserIdsByGameId(RECORDED_GAME_ID)).thenReturn(Set.of(), Set.of());

            commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal);

            verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal);
            verify(recordedGameAthletes).added(RECORDED_GAME_ID, Set.of(), CALLER_ID);
            verify(recordedGameAthletes, never()).added(any(), argThat(ids -> ids.contains(60L)), any());
        }

        @Test
        void plannedGame_selfAdd_neitherReadsNorRejoins() {
            stubEveryPermission(true);
            CreateIndividualParticipantRequest selfRow = individualRequest(SINGLES_ID, CALLER_ID);

            commands.addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            commands.addIndividualParticipant(selfRow, principal);

            verify(gameParticipantService).addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            verify(gameParticipantService)
                    .createIndividualParticipant(lockOn(SINGLES_ID), eq(CALLER_ID), eq(principal));
            verifyNoInteractions(gameAthleteRepository, recordedGameAthletes);
        }
    }

    @Nested
    class GameLock {

        private static final Long GROUP_ID = 45L;

        @Test
        void addUserToTeamInstance_locksParentGameAndTeam_thenReadsTheRoster() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(LEAGUE_TEAM_ID, 60L, principal);

            InOrder order = inOrder(
                    permissionService, gameWriteGate, gameSideRepository, followService, gameParticipantService);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameWriteGate).lockForWrite(LEAGUE_GAME_ID);
            order.verify(gameSideRepository).findWithLockById(LEAGUE_TEAM_ID);
            order.verify(gameSideRepository).findRosterRowsByIdIn(List.of(LEAGUE_TEAM_ID));
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            order.verify(gameParticipantService).addUserToTeamInstance(LEAGUE_TEAM_ID, 60L, principal);
        }

        @Test
        void addIndividualParticipant_locksTheGame() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            CreateIndividualParticipantRequest request = individualRequest(SINGLES_ID, 60L);

            commands.addIndividualParticipant(request, principal);

            verifyAuthorizedThenLockedThenBlockChecked(SINGLES_ID)
                    .verify(gameParticipantService)
                    .createIndividualParticipant(lockOn(SINGLES_ID), eq(60L), eq(principal));
        }

        @Test
        void createTeamInstance_locksTheGame() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            CreateTeamInstanceRequest request = teamRequest(GAME_ID, Set.of(60L));

            commands.createTeamInstance(request, principal);

            verifyAuthorizedThenLockedThenBlockChecked(GAME_ID)
                    .verify(gameParticipantService)
                    .createTeamInstance(lockOn(GAME_ID), eq(request), eq(principal));
        }

        private InOrder verifyAuthorizedThenLockedThenBlockChecked(Long gameId) {
            InOrder order = inOrder(permissionService, gameWriteGate, followService, gameParticipantService);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameWriteGate).lockForWrite(gameId);
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            return order;
        }

        @Test
        void addUserToTeamInstance_gameGoneAtTheLock_teamNotFound_withTheTeamIdOnly() {
            stubEveryPermission(true);
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage(new ResourceNotFoundException(TEAM_INSTANCE, "id", TEAM_ID).getMessage());
            verifyNoInteractions(followService, gameParticipantService);
        }

        @Test
        void addIndividualParticipant_gameGoneAtTheLock_gameNotFound() {
            stubEveryPermission(true);
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.empty());

            List<ThrowingCallable> gamePaths = List.of(
                    () -> commands.addIndividualParticipant(individualRequest(GAME_ID, 60L), principal),
                    () -> commands.createTeamInstance(teamRequest(GAME_ID, Set.of(60L)), principal));
            for (ThrowingCallable call : gamePaths) {
                assertThatThrownBy(call)
                        .isInstanceOf(ResourceNotFoundException.class)
                        .hasMessage(new ResourceNotFoundException("game", "id", GAME_ID).getMessage());
            }
            verifyNoInteractions(followService, gameParticipantService);
        }

        @Test
        void recordedBranch_readsIsRecordedFromTheLockedGame() {
            stubEveryPermission(true);
            for (Long gameId : List.of(GAME_ID, SINGLES_ID)) {
                Game recordedSinceTheRead = gameOf(
                        new AuthRow(gameId, GameStatus.COMPLETE, GameVisibility.PUBLIC, null, null, RECORDED_AT));
                when(gameWriteGate.lockForWrite(gameId)).thenReturn(Optional.of(locked(recordedSinceTheRead)));
                when(recordedGameAthletes.selfRemoved(gameId, Set.of(60L))).thenReturn(Set.of(60L));
            }

            assertRefused(() -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal), WrongStateException.class);
            assertRefused(
                    () -> commands.addIndividualParticipant(individualRequest(SINGLES_ID, 60L), principal),
                    WrongStateException.class);
        }

        @Test
        void recordedLeagueOrGroupGame_isAdmittedUnderTheRecordedRules() {
            stubEveryPermission(true);
            Long leagueGameId = 8L;
            Long groupGameId = 9L;
            games.put(
                    leagueGameId,
                    new AuthRow(
                            leagueGameId, GameStatus.COMPLETE, GameVisibility.PUBLIC, LEAGUE_ID, null, RECORDED_AT));
            games.put(
                    groupGameId,
                    new AuthRow(groupGameId, GameStatus.COMPLETE, GameVisibility.PUBLIC, null, GROUP_ID, RECORDED_AT));
            rosterRows.add(new RosterRow(16L, leagueGameId, null));
            rosterRows.add(new RosterRow(17L, groupGameId, null));
            when(gameOwnershipResolver.resolve(leagueGameId)).thenReturn(new GameOwnership(CALLER_ID, List.of()));
            when(gameOwnershipResolver.resolve(groupGameId)).thenReturn(new GameOwnership(CALLER_ID, List.of()));

            commands.addUserToTeamInstance(16L, 60L, principal);
            commands.addUserToTeamInstance(17L, 60L, principal);
            metadata = tennis(TennisFormat.SINGLES);
            commands.addIndividualParticipant(individualRequest(leagueGameId, 60L), principal);
            commands.addIndividualParticipant(individualRequest(groupGameId, 60L), principal);

            verify(gameSideRepository).findRosterRowsByGameId(leagueGameId);
            verify(gameSideRepository).findRosterRowsByGameId(groupGameId);
            verify(gameSideRepository).countByGame_Id(leagueGameId);
            verify(gameSideRepository).countByGame_Id(groupGameId);
            verify(recordedGameAthletes, times(2)).added(eq(leagueGameId), any(), eq(CALLER_ID));
            verify(recordedGameAthletes, times(2)).added(eq(groupGameId), any(), eq(CALLER_ID));
            verify(gameWriteGate, times(2)).lockForWrite(leagueGameId);
            verify(gameWriteGate, times(2)).lockForWrite(groupGameId);
        }

        @Test
        void unauthorizedCaller_takesNoGameLock() {
            stubEveryPermission(false);
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addIndividualParticipant(individualRequest(SINGLES_ID, 60L), principal),
                    () -> commands.createTeamInstance(teamRequest(GAME_ID, Set.of(60L)), principal),
                    () -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verifyNoInteractions(gameWriteGate);
        }

        @Test
        void teamGoneAtTheLockedRosterRead_teamNotFound_withTheCallersTeamId() {
            stubEveryPermission(true);
            when(gameSideRepository.findRosterRowsByIdIn(List.of(TEAM_ID)))
                    .thenReturn(List.of(new RosterRow(TEAM_ID, GAME_ID, 50L)))
                    .thenReturn(List.of());

            assertThatThrownBy(() -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage(new ResourceNotFoundException(TEAM_INSTANCE, "id", TEAM_ID).getMessage());
            verify(gameWriteGate).lockForWrite(GAME_ID);
            verifyNoInteractions(followService, gameParticipantService);
        }
    }

    private static LockedGame lockOn(Long gameId) {
        return argThat(locked -> locked != null && gameId.equals(locked.game().getId()));
    }

    private static Game gameOf(GameAuthRow row) {
        Game game = new Game();
        game.setId(row.getId());
        game.setGameStatus(row.getGameStatus());
        game.setVisibility(row.getVisibility());
        game.setLeagueId(row.getLeagueId());
        game.setGroupId(row.getGroupId());
        game.setResultRecordedAt(row.getResultRecordedAt());
        return game;
    }

    private void assertNotAddable(ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(
                        ResourceNotFoundException.class,
                        e -> assertThat(e.getResourceName()).isEqualTo("user"));
        verifyNoInteractions(gameParticipantService);
    }

    private void assertRefused(ThrowingCallable call, Class<? extends RuntimeException> refusal) {
        assertThatThrownBy(call).isInstanceOf(refusal);
        verifyNoInteractions(gameParticipantService);
    }

    private void putOnRecordedTeam(Long teamId, Long userId) {
        rosterRows.add(new RosterRow(teamId, RECORDED_GAME_ID, userId));
    }

    private static GameMetadataEntity basketball() {
        BasketballGameMetadata basketball = new BasketballGameMetadata();
        basketball.setFormat(BasketballFormat.FIVE_ON_FIVE);
        return basketball;
    }

    private static GameMetadataEntity tennisDoubles() {
        return tennis(TennisFormat.DOUBLES);
    }

    private static GameMetadataEntity tennis(TennisFormat format) {
        TennisGameMetadata tennis = new TennisGameMetadata();
        tennis.setFormat(format);
        return tennis;
    }

    private void assertDenied(ThrowingCallable call, String text) {
        assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class).hasMessage(text);
        verifyNoInteractions(gameParticipantService, gameWriteGate);
        verify(gameRepository, never()).findById(any());
        verify(gameRepository, never()).findAllById(any());
        verify(gameSideRepository, never()).findWithLockById(any());
    }

    private static void assertNotFound(ThrowingCallable call, String resourceName, Long id) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResourceNotFoundException.class, e -> {
            assertThat(e.getResourceName()).isEqualTo(resourceName);
            assertThat(e.getFieldValue()).isEqualTo(id);
        });
    }

    private void stubPermission(PlaygroundResourceAction action, boolean allowed) {
        stubPermissions(Map.of(action, allowed));
    }

    private void stubEveryPermission(boolean allowed) {
        Map<PlaygroundResourceAction, Boolean> answer = new EnumMap<>(PlaygroundResourceAction.class);
        for (PlaygroundResourceAction action : PlaygroundResourceAction.values()) {
            answer.put(action, allowed);
        }
        stubPermissions(answer);
    }

    private void stubPermissions(Map<PlaygroundResourceAction, Boolean> answer) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenAnswer(invocation -> {
                    PermissionActionsOnResource request = invocation.getArgument(1);
                    checked.add(request.getResource());
                    return answer;
                });
    }

    private static CreateIndividualParticipantRequest individualRequest(Long gameId, Long userId) {
        CreateIndividualParticipantRequest request = new CreateIndividualParticipantRequest();
        request.setGameId(gameId);
        request.setUserId(userId);
        return request;
    }

    private static CreateTeamInstanceRequest teamRequest(Long gameId, Set<Long> userIds) {
        CreateTeamInstanceRequest request = new CreateTeamInstanceRequest();
        request.setGameId(gameId);
        request.setName("Team");
        request.setUserIds(userIds);
        return request;
    }

    private static String stringAttribute(PermissionResource resource, String name) {
        PermissionAttribute attribute = resource.getAttributes().get(name);
        return attribute == null
                ? null
                : attribute.getAttributeValue().toValue().getStringValue();
    }

    private static List<String> stringListAttribute(PermissionResource resource, String name) {
        return resource.getAttributes().get(name).getAttributeValue().toValue().getListValue().getValuesList().stream()
                .map(value -> value.getStringValue())
                .toList();
    }

    private static boolean boolAttribute(PermissionResource resource, String name) {
        return resource.getAttributes().get(name).getAttributeValue().toValue().getBoolValue();
    }

    private record AuthRow(
            Long getId,
            GameStatus getGameStatus,
            GameVisibility getVisibility,
            Long getLeagueId,
            Long getGroupId,
            Instant getResultRecordedAt)
            implements GameAuthRow {}

    private record RosterRow(Long getSideId, Long getGameId, Long getPlayerId, Long getUserId)
            implements SideRosterRow {

        RosterRow(Long sideId, Long gameId, Long userId) {
            this(sideId, gameId, userId, userId);
        }
    }
}
