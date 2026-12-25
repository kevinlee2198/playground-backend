package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.sport.ParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballParticipantMetadataInputGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.exception.PlayerLeftGameException;
import com.wilton.playground.core.exception.PlayerNotAddableException;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamGuestCount;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.TeamRosterRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParentAdmins;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.UserRosterCommands;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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
import org.springframework.graphql.data.ArgumentValue;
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
    private static final Long RECORDED_TEAM_1 = 13L;
    private static final Long RECORDED_TEAM_2 = 14L;
    private static final Long PLANNED_TEAM_2 = 19L;
    private static final Instant RECORDED_AT = Instant.parse("2026-12-01T18:00:00Z");

    private static final String TEAM_INSTANCE = "team-instance";
    private static final String INDIVIDUAL_PARTICIPANT = "individual-participant";
    private static final String BATCH_UPDATE_DENIED =
            "User cannot update all requested team instances. Batch operations require authorization for every item.";

    @Mock
    private GameParticipantService gameParticipantService;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private IndividualParticipantRepository individualParticipantRepository;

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
    private RecordedGamePlayers recordedGamePlayers;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private GameParentAdmins gameParentAdmins;

    private UserRosterCommands commands;
    private GameMetadataEntity metadata = basketball();

    private final PlaygroundPrincipal principal = TestConstants.principal(CALLER_ID);
    private final Map<Long, GameAuthRow> games = new HashMap<>();
    private final List<TeamRosterRow> rosterRows = new ArrayList<>();
    private final List<PermissionResource> checked = new ArrayList<>();
    private final Set<Long> missingAccounts = new HashSet<>();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        commands = new UserRosterCommandsImpl(
                gameParticipantService,
                gameRepository,
                gameWriteGate,
                teamInstanceRepository,
                individualParticipantRepository,
                gameOwnershipResolver,
                gameInviteeResolver,
                new GamePermissionPrincipals(userId -> new GroupAccess(Set.of(), Set.of()), userId -> Set.of()),
                permissionService,
                followService,
                recordedGamePlayers,
                gameMetadataService,
                playgroundUserRepository,
                new SelfJoinAcrossABlock(followService, gameParentAdmins));

        games.put(GAME_ID, new AuthRow(GAME_ID, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, null, null));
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
        when(gameRepository.findWithLockById(anyLong()))
                .thenAnswer(invocation -> Optional.ofNullable(games.get(invocation.<Long>getArgument(0)))
                        .map(UserRosterCommandsImplTest::lockedGame));
        when(gameRepository.findWithLockByIdInOrderByIdAsc(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return ids.stream()
                    .sorted()
                    .map(games::get)
                    .filter(Objects::nonNull)
                    .map(UserRosterCommandsImplTest::lockedGame)
                    .toList();
        });
        when(teamInstanceRepository.findRosterRowsByIdIn(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return rosterRows.stream()
                    .filter(row -> ids.contains(row.getTeamInstanceId()))
                    .toList();
        });
        when(teamInstanceRepository.findRosterRowsByGameId(anyLong())).thenAnswer(invocation -> {
            Long gameId = invocation.getArgument(0);
            return rosterRows.stream()
                    .filter(row -> gameId.equals(row.getGameId()))
                    .toList();
        });
        when(gameMetadataService.getGameMetadata(any())).thenAnswer(invocation -> metadata);
        when(playgroundUserRepository.findIdsByIdIn(anyCollection())).thenAnswer(invocation -> {
            Set<Long> existing = new HashSet<>(invocation.<Collection<Long>>getArgument(0));
            existing.removeAll(missingAccounts);
            return existing;
        });
        when(gameOwnershipResolver.resolve(GAME_ID)).thenReturn(new GameOwnership(OWNER_ID, List.of()));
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
            stubPermission(PlaygroundResourceAction.CREATE, false);

            assertDenied(
                    () -> commands.addIndividualParticipant(individualRequest(GAME_ID, 60L), principal),
                    "User cannot CREATE on individual-participant");
        }

        @Test
        void denied_addIndividualParticipants_throwsAccessDenied_andTouchesNoLockOrWriter() {
            stubPermission(PlaygroundResourceAction.CREATE, false);

            assertDenied(
                    () -> commands.addIndividualParticipants(GAME_ID, Set.of(60L, 61L), principal),
                    "User cannot CREATE on individual-participant");
        }

        @Test
        void denied_createTeamInstance_throwsAccessDenied_andTouchesNoLockOrWriter() {
            stubPermission(PlaygroundResourceAction.CREATE, false);
            when(teamInstanceRepository.findByGame_IdAndRequestId(any(), any()))
                    .thenReturn(Optional.of(new TeamInstance()));

            assertDenied(
                    () -> commands.createTeamInstance(teamRequest(GAME_ID, Set.of(60L)), principal),
                    "User cannot CREATE on team-instance");
        }

        @Test
        void denied_createTeamInstances_throwsAccessDenied_andTouchesNoLockOrWriter() {
            stubPermission(PlaygroundResourceAction.CREATE, false);

            assertDenied(
                    () -> commands.createTeamInstances(
                            List.of(teamRequest(GAME_ID, Set.of(60L)), teamRequest(GAME_ID, null)), principal),
                    "User cannot CREATE on team-instance");
        }

        @Test
        void denied_updateTeamInstance_throwsAccessDenied_andTouchesNoLockOrWriter() {
            stubPermission(PlaygroundResourceAction.UPDATE, false);

            assertDenied(
                    () -> commands.updateTeamInstance(rosterUpdate(TEAM_ID, Set.of(60L)), principal),
                    "User cannot UPDATE on team-instance");
        }

        @Test
        void denied_updateTeamInstances_throwsAccessDenied_andTouchesNoLockOrWriter() {
            stubPermission(PlaygroundResourceAction.UPDATE, false);

            assertDenied(
                    () -> commands.updateTeamInstances(
                            List.of(rosterUpdate(TEAM_ID, Set.of(60L)), rosterUpdate(LEAGUE_TEAM_ID, Set.of(61L))),
                            principal),
                    BATCH_UPDATE_DENIED);
        }

        @Test
        void denied_addUserToTeamInstance_throwsAccessDenied_andTouchesNoLockOrWriter() {
            stubPermission(PlaygroundResourceAction.ADD_USER, false);

            assertDenied(
                    () -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal),
                    "User cannot ADD_USER on team-instance");
        }

        @Test
        void denied_addUsersToTeamInstance_throwsAccessDenied_andTouchesNoLockOrWriter() {
            stubPermission(PlaygroundResourceAction.ADD_USER, false);

            assertDenied(
                    () -> commands.addUsersToTeamInstance(TEAM_ID, Set.of(60L, 61L), principal),
                    "User cannot ADD_USER on team-instance");
        }

        @Test
        void addUsersToTeamInstance_oneResourcePerTarget_withTheCurrentRoster() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            Set<Long> userIds = new LinkedHashSet<>(List.of(60L, 61L));

            commands.addUsersToTeamInstance(TEAM_ID, userIds, principal);

            assertThat(checked).hasSize(2).allSatisfy(resource -> {
                assertThat(resource.getKind()).isEqualTo(TEAM_INSTANCE);
                assertThat(stringListAttribute(resource, "team_member_ids")).containsExactlyInAnyOrder("50", "51");
                assertThat(stringAttribute(resource, "game_owner_id")).isEqualTo("100");
            });
            assertThat(checked).extracting(PermissionResource::getId).containsExactly("10#0", "10#1");
            assertThat(checked)
                    .extracting(resource -> stringAttribute(resource, "target_user_id"))
                    .containsExactly("60", "61");
            verify(gameParticipantService).addUsersToTeamInstance(TEAM_ID, userIds, principal);
        }

        @Test
        void addUsersToTeamInstance_empty_oneResourceWithoutTarget() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUsersToTeamInstance(TEAM_ID, Set.of(), principal);

            assertThat(checked).singleElement().satisfies(resource -> {
                assertThat(resource.getId()).isEqualTo("10");
                assertThat(resource.getAttributes()).doesNotContainKey("target_user_id");
                assertThat(stringListAttribute(resource, "team_member_ids")).containsExactlyInAnyOrder("50", "51");
            });
            verify(gameParticipantService).addUsersToTeamInstance(TEAM_ID, Set.of(), principal);
        }

        @Test
        void addUsersToTeamInstance_emptyTeam_sendsAnEmptyRoster() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUsersToTeamInstance(LEAGUE_TEAM_ID, Set.of(60L), principal);

            assertThat(checked).singleElement().satisfies(resource -> {
                assertThat(resource.getId()).isEqualTo("11");
                assertThat(stringListAttribute(resource, "team_member_ids")).isEmpty();
                assertThat(stringAttribute(resource, "target_user_id")).isEqualTo("60");
            });
            verify(gameParticipantService).addUsersToTeamInstance(LEAGUE_TEAM_ID, Set.of(60L), principal);
        }

        @Test
        void addIndividualParticipants_oneResourcePerUser_thenDelegatesInTheSetsOrder() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            IndividualParticipant first = new IndividualParticipant();
            IndividualParticipant second = new IndividualParticipant();
            IndividualParticipant third = new IndividualParticipant();
            Map<Long, IndividualParticipant> byUserId = Map.of(62L, first, 60L, second, 61L, third);
            when(gameParticipantService.createIndividualParticipant(any(), eq(principal)))
                    .thenAnswer(invocation -> byUserId.get(invocation
                            .<CreateIndividualParticipantRequest>getArgument(0)
                            .getUserId()));

            List<IndividualParticipant> added =
                    commands.addIndividualParticipants(GAME_ID, new LinkedHashSet<>(List.of(62L, 60L, 61L)), principal);

            assertThat(checked)
                    .allSatisfy(resource -> assertThat(resource.getKind()).isEqualTo(INDIVIDUAL_PARTICIPANT));
            assertThat(checked).extracting(PermissionResource::getId).containsExactly("new#0", "new#1", "new#2");
            assertThat(checked)
                    .extracting(resource -> stringAttribute(resource, "participant_user_id"))
                    .containsExactly("62", "60", "61");
            InOrder delegated = inOrder(gameParticipantService);
            for (Long userId : List.of(62L, 60L, 61L)) {
                delegated
                        .verify(gameParticipantService)
                        .createIndividualParticipant(
                                argThat(r -> GAME_ID.equals(r.getGameId()) && userId.equals(r.getUserId())),
                                eq(principal));
            }
            assertThat(added).containsExactly(first, second, third);
        }

        @Test
        void teamEditWithoutUserIds_denied_isRefusedBeforeTheServiceIsCalled() {
            stubPermission(PlaygroundResourceAction.UPDATE, false);
            UpdateTeamInstanceRequest rename = renameUpdate(TEAM_ID);

            assertThatThrownBy(() -> commands.updateTeamInstance(rename, principal))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> commands.updateTeamInstances(List.of(rename), principal))
                    .isInstanceOf(AccessDeniedException.class);

            verifyNoInteractions(gameParticipantService, gameWriteGate);
        }

        @Test
        void updateTeamInstances_empty_delegatesWithoutAnyCheckOrRead() {
            commands.updateTeamInstances(List.of(), principal);

            verifyNoInteractions(permissionService, gameRepository, teamInstanceRepository);
            verify(gameParticipantService).updateTeamInstances(List.of(), principal);
        }

        @Test
        void updateTeamInstances_oneTeamMissing_notFound_onlyForACallerAllowedOnTheOthers() {
            List<UpdateTeamInstanceRequest> requests =
                    List.of(rosterUpdate(TEAM_ID, Set.of(60L)), rosterUpdate(98L, Set.of(61L)), rosterCleared(99L));

            stubPermission(PlaygroundResourceAction.UPDATE, false);
            assertThatThrownBy(() -> commands.updateTeamInstances(requests, principal))
                    .isInstanceOf(AccessDeniedException.class);
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            assertNotFound(() -> commands.updateTeamInstances(requests, principal), TEAM_INSTANCE, 98L);

            verifyNoInteractions(gameParticipantService, gameWriteGate);
        }

        @Test
        void updateTeamInstances_teamWhoseGameVanished_notFound_withoutLockOrService() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            rosterRows.add(new RosterRow(VANISHED_GAME_TEAM_ID, VANISHED_GAME_ID, 52L));
            List<UpdateTeamInstanceRequest> requests =
                    List.of(rosterUpdate(TEAM_ID, Set.of(61L)), rosterUpdate(VANISHED_GAME_TEAM_ID, Set.of(60L)));

            assertNotFound(
                    () -> commands.updateTeamInstances(requests, principal), TEAM_INSTANCE, VANISHED_GAME_TEAM_ID);

            verifyNoInteractions(gameParticipantService, gameWriteGate);
        }

        @Test
        void teamWhoseGameVanished_addUserAndUpdate_throwTeamInstanceNotFound() {
            rosterRows.add(new RosterRow(VANISHED_GAME_TEAM_ID, VANISHED_GAME_ID, 52L));

            assertNotFound(
                    () -> commands.addUserToTeamInstance(VANISHED_GAME_TEAM_ID, 60L, principal),
                    TEAM_INSTANCE,
                    VANISHED_GAME_TEAM_ID);
            assertNotFound(
                    () -> commands.addUsersToTeamInstance(VANISHED_GAME_TEAM_ID, Set.of(60L), principal),
                    TEAM_INSTANCE,
                    VANISHED_GAME_TEAM_ID);
            assertNotFound(
                    () -> commands.updateTeamInstance(rosterUpdate(VANISHED_GAME_TEAM_ID, Set.of(60L)), principal),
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
            assertNotFound(
                    () -> commands.updateTeamInstance(rosterUpdate(VANISHED_GAME_TEAM_ID, Set.of(60L)), principal),
                    TEAM_INSTANCE,
                    VANISHED_GAME_TEAM_ID);
            assertNotFound(
                    () -> commands.updateTeamInstances(
                            List.of(rosterUpdate(VANISHED_GAME_TEAM_ID, Set.of(60L))), principal),
                    TEAM_INSTANCE,
                    VANISHED_GAME_TEAM_ID);
            verifyNoInteractions(permissionService, gameWriteGate, gameParticipantService);
        }

        @Test
        void updateTeamInstances_acrossTwoGames_eachResourceCarriesItsGamesOwner_andItsTeamId() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            List<UpdateTeamInstanceRequest> requests =
                    List.of(rosterUpdate(TEAM_ID, Set.of(60L)), emptyUpdate(LEAGUE_TEAM_ID));

            commands.updateTeamInstances(requests, principal);

            assertThat(checked).extracting(PermissionResource::getId).containsExactly("10#0", "11#1");
            assertThat(checked)
                    .extracting(resource -> stringAttribute(resource, "game_owner_id"))
                    .containsExactly("100", "200");
            assertThat(checked)
                    .extracting(resource -> stringAttribute(resource, "game_league_id"))
                    .containsExactly(null, "40");
            assertThat(checked).allSatisfy(resource -> {
                assertThat(resource.getKind()).isEqualTo(TEAM_INSTANCE);
                assertThat(resource.getAttributes()).doesNotContainKeys("team_member_ids", "target_user_id");
            });
            verify(permissionService).hasPermission(any(PermissionPrincipal.class), anyList());
            verify(gameParticipantService).updateTeamInstances(requests, principal);
        }

        @Test
        void unknownTeam_throwsTeamInstanceNotFound_unknownGame_throwsGameNotFound() {
            assertNotFound(() -> commands.addUserToTeamInstance(999L, 60L, principal), TEAM_INSTANCE, 999L);
            assertNotFound(
                    () -> commands.updateTeamInstance(rosterUpdate(999L, Set.of(60L)), principal), TEAM_INSTANCE, 999L);
            assertNotFound(
                    () -> commands.addIndividualParticipant(individualRequest(999L, 60L), principal), "game", 999L);
            verifyNoInteractions(permissionService, gameParticipantService);
        }

        @Test
        void createTeamInstances_mixedGames_throwsIllegalArgumentBeforeAnyRead() {
            assertThatThrownBy(() -> commands.createTeamInstances(
                            List.of(teamRequest(GAME_ID, Set.of()), teamRequest(LEAGUE_GAME_ID, Set.of())), principal))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("All team instance requests in a batch must target the same game");
            verifyNoInteractions(
                    gameRepository,
                    gameOwnershipResolver,
                    gameInviteeResolver,
                    permissionService,
                    gameParticipantService);
        }

        @Test
        void createTeamInstances_empty_delegatesWithoutAnyCheckOrRead() {
            List<CreateTeamInstanceRequest> requests = List.of();

            commands.createTeamInstances(requests, principal);

            verifyNoInteractions(permissionService, gameRepository, gameOwnershipResolver, gameInviteeResolver);
            verify(gameParticipantService).createTeamInstances(requests, principal);
        }

        @Test
        void createTeamInstance_nullUserIds_isTreatedAsNone() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            CreateTeamInstanceRequest request = teamRequest(GAME_ID, null);

            commands.createTeamInstance(request, principal);

            assertThat(checked).singleElement().satisfies(resource -> {
                assertThat(resource.getKind()).isEqualTo(TEAM_INSTANCE);
                assertThat(resource.getId()).isNull();
                assertThat(resource.getAttributes()).doesNotContainKeys("team_member_ids", "target_user_id");
            });
            verify(gameParticipantService).createTeamInstance(request, principal);
        }
    }

    @Nested
    class Admission {

        @Test
        void ownerAddsAnAccountThatBlocksTheOwner_throwsPlayerNotAddable_withThatId_delegatesNothing() {
            PlaygroundPrincipal owner = TestConstants.principal(OWNER_ID);
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(followService.blockedAmong(Set.of(30L), Set.of(OWNER_ID))).thenReturn(Set.of(30L));

            assertNotAddable(() -> commands.addUserToTeamInstance(TEAM_ID, 30L, owner), 30L);
            verify(followService).blockedAmong(Set.of(30L), Set.of(OWNER_ID));
        }

        @Test
        void editorAdds_checksAgainstTheCallerOnly_notTheOwner() {
            PlaygroundPrincipal editor = TestConstants.principal(EDITOR_ID);
            stubPermission(PlaygroundResourceAction.CREATE, true);
            CreateIndividualParticipantRequest request = individualRequest(GAME_ID, 30L);

            commands.addIndividualParticipant(request, editor);

            verify(followService).blockedAmong(Set.of(30L), Set.of(EDITOR_ID));
            verifyNoMoreInteractions(followService);
            verify(gameParticipantService).createIndividualParticipant(request, editor);
        }

        @Test
        void createTeamInstances_oneQueryOverEveryTeamsAccounts_refusesTheBlockedOne_delegatesNothing() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(followService.blockedAmong(Set.of(30L, 31L, 32L), Set.of(CALLER_ID)))
                    .thenReturn(Set.of(32L));
            List<CreateTeamInstanceRequest> requests =
                    List.of(teamRequest(GAME_ID, Set.of(30L, 31L)), teamRequest(GAME_ID, Set.of(31L, 32L, CALLER_ID)));

            assertNotAddable(() -> commands.createTeamInstances(requests, principal), 32L);
            verify(followService).blockedAmong(Set.of(30L, 31L, 32L), Set.of(CALLER_ID));
            verifyNoMoreInteractions(followService);
        }

        @Test
        void updateTeamInstances_onlyRosterCleared_runsNoBlockQuery_andDelegates() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            List<UpdateTeamInstanceRequest> requests = List.of(rosterUpdate(TEAM_ID, Set.of()));

            commands.updateTeamInstances(requests, principal);

            verifyNoInteractions(followService);
            verify(gameParticipantService).updateTeamInstances(requests, principal);
        }

        @Test
        void severalRefused_listsAllIdsAscending() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(followService.blockedAmong(Set.of(31L, 32L, 33L), Set.of(CALLER_ID)))
                    .thenReturn(new LinkedHashSet<>(List.of(33L, 31L)));

            assertNotAddable(
                    () -> commands.addIndividualParticipants(
                            GAME_ID, new LinkedHashSet<>(List.of(33L, 32L, 31L)), principal),
                    31L,
                    33L);
        }

        @Test
        void singlesSelfAdd_noBlock_oneBlockQueryOverTheOwnerPerPath() {
            stubEveryPermission(true);

            commands.addIndividualParticipant(individualRequest(GAME_ID, CALLER_ID), principal);
            commands.addIndividualParticipants(GAME_ID, Set.of(CALLER_ID), principal);

            verify(followService, times(2)).blockedAmong(Set.of(CALLER_ID), Set.of(OWNER_ID));
            verifyNoMoreInteractions(followService);
            verify(gameParticipantService, times(2))
                    .createIndividualParticipant(
                            argThat(request -> CALLER_ID.equals(request.getUserId())), eq(principal));
        }

        @Test
        void teamSelfAdd_noBlockQueryInTheCommandsLayer() {
            stubEveryPermission(true);

            commands.addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            commands.addUsersToTeamInstance(TEAM_ID, Set.of(CALLER_ID), principal);

            verifyNoInteractions(followService);
            verify(gameParticipantService).addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            verify(gameParticipantService).addUsersToTeamInstance(TEAM_ID, Set.of(CALLER_ID), principal);
        }

        @Test
        void createTeamInstance_selfAdd_runsNoBlockQuery() {
            stubEveryPermission(true);

            commands.createTeamInstance(teamRequest(GAME_ID, Set.of(CALLER_ID)), principal);

            verifyNoInteractions(followService);
        }

        @Test
        void addUser_excludesTheCurrentRoster() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(TEAM_ID, 50L, principal);
            commands.addUsersToTeamInstance(TEAM_ID, Set.of(50L, 51L, 60L), principal);

            verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            verifyNoMoreInteractions(followService);
        }

        @Test
        void updateTeamInstance_checksOnlyNewlyAddedAccounts_andNoneWhenTheRosterIsCleared() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            UpdateTeamInstanceRequest replace = rosterUpdate(TEAM_ID, Set.of(50L, 60L, CALLER_ID));
            UpdateTeamInstanceRequest keep = rosterUpdate(TEAM_ID, Set.of(50L, 51L));
            UpdateTeamInstanceRequest clear = rosterUpdate(TEAM_ID, Set.of());

            commands.updateTeamInstance(replace, principal);
            commands.updateTeamInstance(keep, principal);
            commands.updateTeamInstance(clear, principal);

            verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            verifyNoMoreInteractions(followService);
            verify(gameParticipantService).updateTeamInstance(replace, principal);
            verify(gameParticipantService).updateTeamInstance(keep, principal);
            verify(gameParticipantService).updateTeamInstance(clear, principal);
        }

        @Test
        void updateTeamInstances_acrossTwoGames_oneQueryOverBothGamesNewAccounts() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            when(followService.blockedAmong(Set.of(60L, 61L, 62L, 63L), Set.of(CALLER_ID)))
                    .thenReturn(Set.of(63L, 61L));
            rosterRows.add(new RosterRow(PLANNED_TEAM_2, GAME_ID, 51L));
            List<UpdateTeamInstanceRequest> requests = List.of(
                    rosterUpdate(TEAM_ID, Set.of(50L, 60L)),
                    rosterUpdate(LEAGUE_TEAM_ID, Set.of(61L, 62L)),
                    rosterUpdate(PLANNED_TEAM_2, Set.of(51L, 63L)));

            assertNotAddable(() -> commands.updateTeamInstances(requests, principal), 61L, 63L);
            verify(followService).blockedAmong(Set.of(60L, 61L, 62L, 63L), Set.of(CALLER_ID));
            verifyNoMoreInteractions(followService);
        }

        @Test
        void denied_neverQueriesBlocks() {
            stubEveryPermission(false);
            when(followService.blockedAmong(anyCollection(), anyCollection())).thenReturn(Set.of(60L));
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addIndividualParticipant(individualRequest(GAME_ID, 60L), principal),
                    () -> commands.addIndividualParticipants(GAME_ID, Set.of(60L), principal),
                    () -> commands.createTeamInstance(teamRequest(GAME_ID, Set.of(60L)), principal),
                    () -> commands.createTeamInstances(List.of(teamRequest(GAME_ID, Set.of(60L))), principal),
                    () -> commands.updateTeamInstance(rosterUpdate(TEAM_ID, Set.of(60L)), principal),
                    () -> commands.updateTeamInstances(List.of(rosterUpdate(TEAM_ID, Set.of(60L))), principal),
                    () -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal),
                    () -> commands.addUsersToTeamInstance(TEAM_ID, Set.of(60L), principal));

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
                    .thenThrow(new GameReadOnlyException(LEAGUE_GAME_ID));

            assertNotAddable(() -> commands.addUserToTeamInstance(LEAGUE_TEAM_ID, 60L, principal), 60L);
            assertThatThrownBy(() -> commands.addUserToTeamInstance(LEAGUE_TEAM_ID, 61L, principal))
                    .isInstanceOf(GameReadOnlyException.class);
        }
    }

    @Nested
    class SelfJoinRefusal {

        private static final String INDIVIDUAL_DENIED = "User cannot CREATE on individual-participant";

        @Test
        void singles_callerInABlockWithTheOwner_refusedWithTheIndividualText_beforeTheLock() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(followService.blockedAmong(Set.of(CALLER_ID), Set.of(OWNER_ID)))
                    .thenReturn(Set.of(CALLER_ID));

            assertDenied(
                    () -> commands.addIndividualParticipant(individualRequest(GAME_ID, CALLER_ID), principal),
                    INDIVIDUAL_DENIED);
            assertDenied(
                    () -> commands.addIndividualParticipants(GAME_ID, Set.of(CALLER_ID, 60L), principal),
                    INDIVIDUAL_DENIED);
        }

        @Test
        void singles_callerAlreadyHasASide_inABlock_stillRefused_noMembershipQuery() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(individualParticipantRepository.findUserIdsByGameId(GAME_ID)).thenReturn(Set.of(CALLER_ID));
            when(followService.blockedAmong(Set.of(CALLER_ID), Set.of(OWNER_ID)))
                    .thenReturn(Set.of(CALLER_ID));

            assertDenied(
                    () -> commands.addIndividualParticipant(individualRequest(GAME_ID, CALLER_ID), principal),
                    INDIVIDUAL_DENIED);
            verifyNoInteractions(individualParticipantRepository);
        }

        @Test
        void organizerAddsSomeoneElse_noSelfJoinCheck() {
            PlaygroundPrincipal owner = TestConstants.principal(OWNER_ID);
            stubPermission(PlaygroundResourceAction.CREATE, true);

            commands.addIndividualParticipant(individualRequest(GAME_ID, 60L), owner);
            commands.addIndividualParticipants(GAME_ID, Set.of(61L), owner);

            verify(followService).blockedAmong(Set.of(60L), Set.of(OWNER_ID));
            verify(followService).blockedAmong(Set.of(61L), Set.of(OWNER_ID));
            verifyNoMoreInteractions(followService);
            verifyNoInteractions(gameParentAdmins);
        }

        @Test
        void policyDenied_neverQueriesBlocks() {
            stubEveryPermission(false);
            when(followService.blockedAmong(anyCollection(), anyCollection())).thenReturn(Set.of(CALLER_ID));
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addIndividualParticipant(individualRequest(GAME_ID, CALLER_ID), principal),
                    () -> commands.addIndividualParticipants(GAME_ID, Set.of(CALLER_ID), principal),
                    () -> commands.addUserToTeamInstance(TEAM_ID, CALLER_ID, principal),
                    () -> commands.addUsersToTeamInstance(TEAM_ID, Set.of(CALLER_ID), principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verifyNoInteractions(followService, gameParentAdmins, gameParticipantService);
        }
    }

    @Nested
    class RecordedGames {

        @Test
        void recordedGame_ownerAddsAnotherAccount_isDelegated_thenAddedWithJoined() {
            stubEveryPermission(true);
            when(recordedGamePlayers.accountsOn(RECORDED_GAME_ID)).thenReturn(Set.of(), Set.of(CALLER_ID, 60L));
            when(recordedGamePlayers.accountsOn(RECORDED_SINGLES_ID)).thenReturn(Set.of(), Set.of(60L, 61L));

            commands.addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(CALLER_ID, 60L), principal);
            commands.addIndividualParticipants(RECORDED_SINGLES_ID, Set.of(60L, 61L), principal);

            InOrder order = inOrder(followService, gameParticipantService, teamInstanceRepository, recordedGamePlayers);
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            order.verify(gameParticipantService)
                    .addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(CALLER_ID, 60L), principal);
            order.verify(teamInstanceRepository).flush();
            order.verify(recordedGamePlayers).accountsOn(RECORDED_GAME_ID);
            order.verify(recordedGamePlayers).rejoined(RECORDED_GAME_ID, CALLER_ID);
            order.verify(recordedGamePlayers).added(RECORDED_GAME_ID, Set.of(CALLER_ID, 60L), CALLER_ID);
            order.verify(followService).blockedAmong(Set.of(60L, 61L), Set.of(CALLER_ID));
            order.verify(gameParticipantService, times(2)).createIndividualParticipant(any(), eq(principal));
            order.verify(teamInstanceRepository).flush();
            order.verify(recordedGamePlayers).accountsOn(RECORDED_SINGLES_ID);
            order.verify(recordedGamePlayers).added(RECORDED_SINGLES_ID, Set.of(60L, 61L), CALLER_ID);
        }

        @Test
        void recordedGame_order_blockBeforeDuplicateBeforeSelfRemoved() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal);

            InOrder order = inOrder(followService, teamInstanceRepository, recordedGamePlayers, gameParticipantService);
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            order.verify(teamInstanceRepository).findRosterRowsByGameId(RECORDED_GAME_ID);
            order.verify(recordedGamePlayers).selfRemoved(RECORDED_GAME_ID, Set.of(60L));
            order.verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal);
        }

        @Test
        void plannedGame_addAnotherAccount_noTagNoEvent() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(TEAM_ID, 60L, principal);

            verify(gameParticipantService).addUserToTeamInstance(TEAM_ID, 60L, principal);
            verifyNoInteractions(recordedGamePlayers);
        }

        @Test
        void recordedGame_refusal_noTagNoEvent() {
            stubEveryPermission(true);
            metadata = tennisDoubles();
            putOnRecordedTeam(RECORDED_TEAM_2, 61L);
            when(followService.blockedAmong(Set.of(62L), Set.of(CALLER_ID))).thenReturn(Set.of(62L));
            when(recordedGamePlayers.selfRemoved(RECORDED_GAME_ID, Set.of(63L))).thenReturn(Set.of(63L));

            assertNotAddable(() -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 62L, principal), 62L);
            assertInvalidInput(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 61L, principal),
                    "userId",
                    "DUPLICATE_PLAYER");
            assertInvalidInput(
                    () -> commands.addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(60L, 64L, 65L), principal),
                    "userIds",
                    "SIDE_SIZE");
            assertLeftGame(() -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 63L, principal), 63L);
            verify(recordedGamePlayers, never()).accountsOn(any());
            verify(recordedGamePlayers, never()).added(any(), any(), any());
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
        void recordedGame_ownerKeepsThemselvesOnTheirOwnTeam_isDelegated() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);
            UpdateTeamInstanceRequest keep = rosterUpdate(RECORDED_TEAM_1, Set.of(CALLER_ID));

            commands.updateTeamInstance(keep, principal);

            verify(gameParticipantService).updateTeamInstance(keep, principal);
        }

        @Test
        void recordedGame_selfAddRules_runAfterAuthorization() {
            stubEveryPermission(false);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);
            when(individualParticipantRepository.findUserIdsByGameId(RECORDED_SINGLES_ID))
                    .thenReturn(Set.of(CALLER_ID));
            when(individualParticipantRepository.countByGame_Id(RECORDED_SINGLES_ID))
                    .thenReturn(2L);
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_2, CALLER_ID, principal),
                    () -> commands.addUsersToTeamInstance(RECORDED_TEAM_2, Set.of(CALLER_ID), principal),
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID)), principal),
                    () -> commands.updateTeamInstance(rosterUpdate(RECORDED_TEAM_2, Set.of(CALLER_ID)), principal),
                    () -> commands.addIndividualParticipant(
                            individualRequest(RECORDED_SINGLES_ID, CALLER_ID), principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verify(teamInstanceRepository, never()).findRosterRowsByGameId(any());
            verifyNoInteractions(individualParticipantRepository, gameParticipantService, recordedGamePlayers);
        }

        @Test
        void recordedGame_unauthorizedCaller_getsForbidden_notPlayerNotAddable() {
            stubEveryPermission(false);
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal),
                    () -> commands.addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(60L), principal),
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(60L)), principal),
                    () -> commands.createTeamInstances(List.of(teamRequest(RECORDED_GAME_ID, Set.of(60L))), principal),
                    () -> commands.updateTeamInstance(rosterUpdate(RECORDED_TEAM_1, Set.of(60L)), principal),
                    () -> commands.updateTeamInstances(List.of(rosterUpdate(RECORDED_TEAM_1, Set.of(60L))), principal),
                    () -> commands.addIndividualParticipant(individualRequest(RECORDED_SINGLES_ID, 60L), principal),
                    () -> commands.addIndividualParticipants(RECORDED_SINGLES_ID, Set.of(60L), principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verifyNoInteractions(followService, gameParticipantService);
        }

        @Test
        void plannedGame_unchanged_addIsDelegated() {
            stubEveryPermission(true);
            when(individualParticipantRepository.countByGame_Id(GAME_ID)).thenReturn(2L);
            rosterRows.add(new RosterRow(PLANNED_TEAM_2, GAME_ID, CALLER_ID));
            CreateIndividualParticipantRequest thirdRow = individualRequest(GAME_ID, CALLER_ID);

            commands.addIndividualParticipant(thirdRow, principal);
            commands.addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            commands.addUserToTeamInstance(TEAM_ID, 60L, principal);

            verify(gameParticipantService).createIndividualParticipant(thirdRow, principal);
            verify(gameParticipantService).addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            verify(gameParticipantService).addUserToTeamInstance(TEAM_ID, 60L, principal);
            verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            assertThat(checked)
                    .allSatisfy(resource ->
                            assertThat(boolAttribute(resource, "game_recorded")).isFalse());
            verify(teamInstanceRepository, never()).findRosterRowsByGameId(any());
            verifyNoInteractions(recordedGamePlayers, gameMetadataService);
        }

        @Test
        void updateTeamInstances_mixedPlannedAndRecorded_oneBlockQuery_addedOnlyForTheRecordedGame() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            when(recordedGamePlayers.accountsOn(RECORDED_GAME_ID)).thenReturn(Set.of(), Set.of(61L, 62L));
            List<UpdateTeamInstanceRequest> requests =
                    List.of(rosterUpdate(TEAM_ID, Set.of(50L, 60L)), rosterUpdate(RECORDED_TEAM_1, Set.of(62L, 61L)));

            commands.updateTeamInstances(requests, principal);

            verify(followService).blockedAmong(Set.of(60L, 61L, 62L), Set.of(CALLER_ID));
            verify(gameParticipantService).updateTeamInstances(requests, principal);
            verify(recordedGamePlayers).added(RECORDED_GAME_ID, Set.of(61L, 62L), CALLER_ID);
            verify(recordedGamePlayers, never()).added(eq(GAME_ID), any(), any());
        }
    }

    @Nested
    class BatchShape {

        @Test
        void updateTeamInstances_sameTeamTwice_illegalArgument_beforeAuthorization() {
            stubEveryPermission(true);
            List<UpdateTeamInstanceRequest> requests = List.of(
                    rosterUpdate(RECORDED_TEAM_1, Set.of(60L)), rosterUpdate(RECORDED_TEAM_1, Set.of(CALLER_ID)));

            assertSameTeamTwiceRefused(requests);
        }

        @Test
        void updateTeamInstances_sameTeamTwice_scoreOnly_refusedToo() {
            assertSameTeamTwiceRefused(List.of(scoreUpdate(TEAM_ID), scoreUpdate(TEAM_ID)));
            assertSameTeamTwiceRefused(
                    List.of(scoreUpdate(TEAM_ID), renameUpdate(LEAGUE_TEAM_ID), renameUpdate(TEAM_ID)));
        }

        private void assertSameTeamTwiceRefused(List<UpdateTeamInstanceRequest> requests) {
            assertThatThrownBy(() -> commands.updateTeamInstances(requests, principal))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("A batch may name each team instance once");
            verifyNoInteractions(
                    permissionService, gameRepository, teamInstanceRepository, gameWriteGate, gameParticipantService);
        }
    }

    @Nested
    class RecordedAdmission {

        @Test
        void ownerOnTeam1_addsThemselvesToTeam2_duplicatePlayer_userId() {
            stubEveryPermission(true);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);

            assertInvalidInput(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_2, CALLER_ID, principal),
                    "userId",
                    "DUPLICATE_PLAYER");
            assertInvalidInput(
                    () -> commands.addUsersToTeamInstance(RECORDED_TEAM_2, Set.of(CALLER_ID), principal),
                    "userIds",
                    "DUPLICATE_PLAYER");
            assertInvalidInput(
                    () -> commands.updateTeamInstance(rosterUpdate(RECORDED_TEAM_2, Set.of(CALLER_ID)), principal),
                    "userIds",
                    "DUPLICATE_PLAYER");
            assertInvalidInput(
                    () -> commands.updateTeamInstances(
                            List.of(rosterUpdate(RECORDED_TEAM_2, Set.of(CALLER_ID))), principal),
                    "userIds",
                    "DUPLICATE_PLAYER");
        }

        @Test
        void ownerOnASide_createsATeamWithThemselves_duplicatePlayer() {
            stubEveryPermission(true);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);

            assertInvalidInput(
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID)), principal),
                    "userIds",
                    "DUPLICATE_PLAYER");
            assertInvalidInput(
                    () -> commands.createTeamInstances(
                            List.of(teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID))), principal),
                    "userIds",
                    "DUPLICATE_PLAYER");
        }

        @Test
        void recordedSingles_ownerWithARow_addsThemselvesAgain_duplicatePlayer() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(individualParticipantRepository.findUserIdsByGameId(RECORDED_SINGLES_ID))
                    .thenReturn(Set.of(CALLER_ID));
            when(individualParticipantRepository.countByGame_Id(RECORDED_SINGLES_ID))
                    .thenReturn(1L);

            assertInvalidInput(
                    () -> commands.addIndividualParticipant(
                            individualRequest(RECORDED_SINGLES_ID, CALLER_ID), principal),
                    "userId",
                    "DUPLICATE_PLAYER");
            assertInvalidInput(
                    () -> commands.addIndividualParticipants(RECORDED_SINGLES_ID, Set.of(CALLER_ID), principal),
                    "userIds",
                    "DUPLICATE_PLAYER");
        }

        @Test
        void recordedSingles_full_ownerWithARow_addsThemselvesAgain_duplicatePlayerBeforeSideSize() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(individualParticipantRepository.findUserIdsByGameId(RECORDED_SINGLES_ID))
                    .thenReturn(Set.of(CALLER_ID));
            when(individualParticipantRepository.countByGame_Id(RECORDED_SINGLES_ID))
                    .thenReturn(2L);

            assertInvalidInput(
                    () -> commands.addIndividualParticipant(
                            individualRequest(RECORDED_SINGLES_ID, CALLER_ID), principal),
                    "userId",
                    "DUPLICATE_PLAYER");
        }

        @Test
        void recordedDoubles_accountOnTheOtherSide_addedToAFullSide_duplicatePlayerBeforeSideSize() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            metadata = tennisDoubles();
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);
            putOnRecordedTeam(RECORDED_TEAM_2, 60L);
            putOnRecordedTeam(RECORDED_TEAM_2, 61L);

            assertInvalidInput(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_2, CALLER_ID, principal),
                    "userId",
                    "DUPLICATE_PLAYER");
        }

        @Test
        void updateTeamInstances_acrossTwoRecordedGames_eachGameCheckedAgainstItsOwnRosters() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            Long secondGameId = 20L;
            Long secondGameTeam1 = 21L;
            Long secondGameTeam2 = 22L;
            games.put(
                    secondGameId,
                    new AuthRow(secondGameId, GameStatus.COMPLETE, GameVisibility.PRIVATE, null, null, RECORDED_AT));
            when(gameOwnershipResolver.resolve(secondGameId)).thenReturn(new GameOwnership(CALLER_ID, List.of()));
            rosterRows.add(new RosterRow(secondGameTeam1, secondGameId, null));
            rosterRows.add(new RosterRow(secondGameTeam2, secondGameId, 60L));

            assertInvalidInput(
                    () -> commands.updateTeamInstances(
                            List.of(
                                    rosterUpdate(RECORDED_TEAM_1, Set.of(60L)),
                                    rosterUpdate(secondGameTeam1, Set.of(60L))),
                            principal),
                    "userIds",
                    "DUPLICATE_PLAYER");
            verify(teamInstanceRepository).findRosterRowsByGameId(RECORDED_GAME_ID);
            verify(teamInstanceRepository).findRosterRowsByGameId(secondGameId);
        }

        @Test
        void updateTeamInstances_sameOtherAccountOnOneSideOfEachOfTwoRecordedGames_isDelegated() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            Long secondGameId = 20L;
            Long secondGameTeam1 = 21L;
            games.put(
                    secondGameId,
                    new AuthRow(secondGameId, GameStatus.COMPLETE, GameVisibility.PRIVATE, null, null, RECORDED_AT));
            when(gameOwnershipResolver.resolve(secondGameId)).thenReturn(new GameOwnership(CALLER_ID, List.of()));
            rosterRows.add(new RosterRow(secondGameTeam1, secondGameId, null));
            List<UpdateTeamInstanceRequest> requests =
                    List.of(rosterUpdate(RECORDED_TEAM_1, Set.of(60L)), rosterUpdate(secondGameTeam1, Set.of(60L)));

            commands.updateTeamInstances(requests, principal);

            verify(gameParticipantService).updateTeamInstances(requests, principal);
        }

        @Test
        void recordedSingles_twoRows_ownerAddsThemselves_sideSize() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(individualParticipantRepository.findUserIdsByGameId(RECORDED_SINGLES_ID))
                    .thenReturn(Set.of(60L));
            when(individualParticipantRepository.countByGame_Id(RECORDED_SINGLES_ID))
                    .thenReturn(2L);

            assertInvalidInput(
                    () -> commands.addIndividualParticipant(
                            individualRequest(RECORDED_SINGLES_ID, CALLER_ID), principal),
                    "userId",
                    "SIDE_SIZE");
            assertInvalidInput(
                    () -> commands.addIndividualParticipants(RECORDED_SINGLES_ID, Set.of(CALLER_ID), principal),
                    "userIds",
                    "SIDE_SIZE");
        }

        @Test
        void recordedSingles_vacatedRow_ownerAddsThemselves_sideSize() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(individualParticipantRepository.findUserIdsByGameId(RECORDED_SINGLES_ID))
                    .thenReturn(Set.of());
            when(individualParticipantRepository.countByGame_Id(RECORDED_SINGLES_ID))
                    .thenReturn(2L);

            assertInvalidInput(
                    () -> commands.addIndividualParticipant(
                            individualRequest(RECORDED_SINGLES_ID, CALLER_ID), principal),
                    "userId",
                    "SIDE_SIZE");
        }

        @Test
        void recordedSingles_oneRow_addTwoAccounts_sideSize() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(individualParticipantRepository.countByGame_Id(RECORDED_SINGLES_ID))
                    .thenReturn(1L);

            assertInvalidInput(
                    () -> commands.addIndividualParticipants(RECORDED_SINGLES_ID, Set.of(60L, 61L), principal),
                    "userIds",
                    "SIDE_SIZE");
        }

        @Test
        void rosterOrNewTeamWithUnknownAccounts_playerNotAddable_missingIdsAscending_noTagNoEvent() {
            stubEveryPermission(true);
            missingAccounts.addAll(Set.of(62L, 60L));
            Set<Long> sent = new LinkedHashSet<>(List.of(CALLER_ID, 62L, 61L, 60L));
            List<ThrowingCallable> calls = List.of(
                    () -> commands.updateTeamInstance(rosterUpdate(RECORDED_TEAM_1, sent), principal),
                    () -> commands.updateTeamInstances(List.of(rosterUpdate(RECORDED_TEAM_1, sent)), principal),
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, sent), principal),
                    () -> commands.createTeamInstances(List.of(teamRequest(RECORDED_GAME_ID, sent)), principal));

            for (ThrowingCallable call : calls) {
                assertNotAddable(call, 60L, 62L);
            }
            verify(playgroundUserRepository, times(4)).findIdsByIdIn(Set.of(60L, 61L, 62L));
            verify(teamInstanceRepository, never()).findRosterRowsByGameId(any());
            verifyNoInteractions(recordedGamePlayers);
        }

        @Test
        void rosterWithAnUnknownAndABlockedAccount_oneRefusalListsBoth() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            missingAccounts.add(62L);
            when(followService.blockedAmong(Set.of(60L, 61L, 62L), Set.of(CALLER_ID)))
                    .thenReturn(Set.of(60L));

            assertNotAddable(
                    () -> commands.updateTeamInstance(rosterUpdate(RECORDED_TEAM_1, Set.of(60L, 61L, 62L)), principal),
                    60L,
                    62L);
        }

        @Test
        void unknownAccountCheck_runsAfterAuthorizationAndTheLock_beforeDuplicates() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            UpdateTeamInstanceRequest request = rosterUpdate(RECORDED_TEAM_1, Set.of(CALLER_ID, 60L));

            commands.updateTeamInstance(request, principal);

            InOrder order = inOrder(
                    permissionService,
                    gameRepository,
                    playgroundUserRepository,
                    teamInstanceRepository,
                    gameParticipantService);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(Set.of(RECORDED_GAME_ID));
            order.verify(playgroundUserRepository).findIdsByIdIn(Set.of(60L));
            order.verify(teamInstanceRepository).findRosterRowsByGameId(RECORDED_GAME_ID);
            order.verify(gameParticipantService).updateTeamInstance(request, principal);
        }

        @Test
        void unauthorizedCaller_withAnUnknownAccount_forbidden_noAccountLookup() {
            stubEveryPermission(false);
            missingAccounts.add(60L);
            List<ThrowingCallable> calls = List.of(
                    () -> commands.updateTeamInstance(rosterUpdate(RECORDED_TEAM_1, Set.of(60L)), principal),
                    () -> commands.updateTeamInstances(List.of(rosterUpdate(RECORDED_TEAM_1, Set.of(60L))), principal),
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(60L)), principal),
                    () -> commands.createTeamInstances(List.of(teamRequest(RECORDED_GAME_ID, Set.of(60L))), principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verifyNoInteractions(playgroundUserRepository, gameParticipantService);
        }

        @Test
        void onlyTheCallerOrTheCurrentRoster_noAccountLookup_isDelegated() {
            stubEveryPermission(true);
            putOnRecordedTeam(RECORDED_TEAM_2, 60L);
            UpdateTeamInstanceRequest callerOnly = rosterUpdate(RECORDED_TEAM_1, Set.of(CALLER_ID));
            UpdateTeamInstanceRequest keepRoster = rosterUpdate(RECORDED_TEAM_2, Set.of(60L));
            CreateTeamInstanceRequest callersTeam = teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID));

            commands.updateTeamInstance(callerOnly, principal);
            commands.updateTeamInstance(keepRoster, principal);
            commands.createTeamInstance(callersTeam, principal);

            verifyNoInteractions(playgroundUserRepository);
            verify(gameParticipantService).updateTeamInstance(callerOnly, principal);
            verify(gameParticipantService).updateTeamInstance(keepRoster, principal);
            verify(gameParticipantService).createTeamInstance(callersTeam, principal);
        }

        @Test
        void plannedGame_unknownAccount_noAccountLookup_isDelegated() {
            stubEveryPermission(true);
            missingAccounts.add(60L);
            UpdateTeamInstanceRequest roster = rosterUpdate(TEAM_ID, Set.of(50L, 60L));
            CreateTeamInstanceRequest team = teamRequest(GAME_ID, Set.of(60L));

            commands.updateTeamInstance(roster, principal);
            commands.updateTeamInstances(List.of(roster), principal);
            commands.createTeamInstance(team, principal);
            commands.createTeamInstances(List.of(team), principal);

            verifyNoInteractions(playgroundUserRepository);
            verify(gameParticipantService).updateTeamInstance(roster, principal);
            verify(gameParticipantService).updateTeamInstances(List.of(roster), principal);
            verify(gameParticipantService).createTeamInstance(team, principal);
            verify(gameParticipantService).createTeamInstances(List.of(team), principal);
        }

        @Test
        void addUsersAndIndividuals_onARecordedGame_noAccountLookup_theDelegatesNotFoundStillAnswers() {
            stubEveryPermission(true);
            missingAccounts.add(60L);
            when(gameParticipantService.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal))
                    .thenThrow(new ResourceNotFoundException("user", "id", 60L));

            assertNotFound(() -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal), "user", 60L);
            commands.addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(60L), principal);
            commands.addIndividualParticipants(RECORDED_SINGLES_ID, Set.of(60L), principal);

            verifyNoInteractions(playgroundUserRepository);
            verify(gameParticipantService).addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(60L), principal);
            verify(gameParticipantService).createIndividualParticipant(any(), eq(principal));
        }

        @Test
        void recordedSingles_oneRowAfterADelete_ownerAddsThemselves_isDelegated() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(individualParticipantRepository.countByGame_Id(RECORDED_SINGLES_ID))
                    .thenReturn(1L);
            CreateIndividualParticipantRequest request = individualRequest(RECORDED_SINGLES_ID, CALLER_ID);

            commands.addIndividualParticipant(request, principal);

            verify(gameParticipantService).createIndividualParticipant(request, principal);
        }

        @Test
        void addUserToTeamInstance_alreadyOnThatTeam_isNotADuplicate() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
        }

        @Test
        void updateTeamInstances_swapTwoPlayersBetweenTeams_isDelegated() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);
            putOnRecordedTeam(RECORDED_TEAM_2, 60L);
            List<UpdateTeamInstanceRequest> swap = List.of(
                    rosterUpdate(RECORDED_TEAM_1, Set.of(60L)), rosterUpdate(RECORDED_TEAM_2, Set.of(CALLER_ID)));

            commands.updateTeamInstances(swap, principal);

            verify(gameParticipantService).updateTeamInstances(swap, principal);
        }

        @Test
        void updateTeamInstances_sameAccountIntoBothTeams_duplicatePlayer_userIds() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);

            assertInvalidInput(
                    () -> commands.updateTeamInstances(
                            List.of(
                                    rosterUpdate(RECORDED_TEAM_1, Set.of(CALLER_ID)),
                                    rosterUpdate(RECORDED_TEAM_2, Set.of(CALLER_ID))),
                            principal),
                    "userIds",
                    "DUPLICATE_PLAYER");
            assertInvalidInput(
                    () -> commands.updateTeamInstances(
                            List.of(
                                    rosterUpdate(RECORDED_TEAM_1, Set.of(60L)),
                                    rosterUpdate(RECORDED_TEAM_2, Set.of(60L, 61L))),
                            principal),
                    "userIds",
                    "DUPLICATE_PLAYER");
        }

        @Test
        void createTeamInstances_sameAccountInTwoNewTeams_duplicatePlayer() {
            stubPermission(PlaygroundResourceAction.CREATE, true);

            assertInvalidInput(
                    () -> commands.createTeamInstances(
                            List.of(
                                    teamRequest(RECORDED_GAME_ID, Set.of(60L)),
                                    teamRequest(RECORDED_GAME_ID, Set.of(61L, 60L))),
                            principal),
                    "userIds",
                    "DUPLICATE_PLAYER");
        }

        @Test
        void updateTeamInstances_callerMovesWithANullOnTheOldTeam_isNotADuplicate() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);
            List<UpdateTeamInstanceRequest> requests =
                    List.of(rosterCleared(RECORDED_TEAM_1), rosterUpdate(RECORDED_TEAM_2, Set.of(CALLER_ID)));

            commands.updateTeamInstances(requests, principal);

            verify(gameParticipantService).updateTeamInstances(requests, principal);
        }

        @Test
        void addUsers_overTheDoublesCap_sideSize_noTagNoNotification() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            metadata = tennisDoubles();
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);

            assertInvalidInput(
                    () -> commands.addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(60L, 61L), principal),
                    "userIds",
                    "SIDE_SIZE");
            verifyNoInteractions(recordedGamePlayers);
        }

        @Test
        void recordedDoubles_oneAccountAndOneGuest_addAnother_sideSize() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            metadata = tennisDoubles();
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);
            when(teamInstanceRepository.findGuestCountsByGameId(RECORDED_GAME_ID))
                    .thenReturn(List.of(new GuestCount(RECORDED_TEAM_1, 1L)));

            assertInvalidInput(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal), "userId", "SIDE_SIZE");
        }

        @Test
        void recordedDoubles_rosterReplacementWithThree_sideSize() {
            stubEveryPermission(true);
            metadata = tennisDoubles();

            assertInvalidInput(
                    () -> commands.updateTeamInstance(
                            rosterUpdate(RECORDED_TEAM_1, Set.of(CALLER_ID, 60L, 61L)), principal),
                    "userIds",
                    "SIDE_SIZE");
            assertInvalidInput(
                    () -> commands.createTeamInstance(
                            teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID, 60L, 61L)), principal),
                    "userIds",
                    "SIDE_SIZE");
        }

        @Test
        void recordedDoubles_fullSideReplacedByTwoOthers_isDelegated() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            metadata = tennisDoubles();
            putOnRecordedTeam(RECORDED_TEAM_1, 60L);
            putOnRecordedTeam(RECORDED_TEAM_1, 61L);
            UpdateTeamInstanceRequest replacement = rosterUpdate(RECORDED_TEAM_1, Set.of(62L, 63L));

            commands.updateTeamInstance(replacement, principal);

            verify(gameParticipantService).updateTeamInstance(replacement, principal);
        }

        @Test
        void recordedBasketball_noCap_rosterOfSix_isDelegated() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            for (Long userId : List.of(60L, 61L, 62L, 63L, 64L)) {
                putOnRecordedTeam(RECORDED_TEAM_1, userId);
            }

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
            verify(teamInstanceRepository, never()).findGuestCountsByGameId(any());
        }

        @Test
        void editorAddsTheSelfRemovedOwner_playerLeftGame_withThatId() {
            PlaygroundPrincipal editor = TestConstants.principal(EDITOR_ID);
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(recordedGamePlayers.selfRemoved(RECORDED_GAME_ID, Set.of(CALLER_ID)))
                    .thenReturn(Set.of(CALLER_ID));

            assertLeftGame(() -> commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, editor), CALLER_ID);
            verify(followService).blockedAmong(Set.of(CALLER_ID), Set.of(EDITOR_ID));
        }

        @Test
        void updateTeamInstance_rosterWithASelfRemovedAccount_playerLeftGame() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            when(recordedGamePlayers.selfRemoved(RECORDED_GAME_ID, Set.of(60L))).thenReturn(Set.of(60L));

            assertLeftGame(
                    () -> commands.updateTeamInstance(rosterUpdate(RECORDED_TEAM_1, Set.of(CALLER_ID, 60L)), principal),
                    60L);
            assertLeftGame(
                    () -> commands.updateTeamInstances(
                            List.of(rosterUpdate(RECORDED_TEAM_2, Set.of(60L, CALLER_ID))), principal),
                    60L);
        }

        @Test
        void createTeamInstances_withASelfRemovedAccount_playerLeftGame() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(recordedGamePlayers.selfRemoved(RECORDED_GAME_ID, Set.of(60L, 61L)))
                    .thenReturn(Set.of(61L));

            assertLeftGame(
                    () -> commands.createTeamInstances(
                            List.of(
                                    teamRequest(RECORDED_GAME_ID, Set.of(60L)),
                                    teamRequest(RECORDED_GAME_ID, Set.of(61L))),
                            principal),
                    61L);
        }

        @Test
        void playerLeftGame_listsEverySelfRemovedId_ascending() {
            stubEveryPermission(true);
            when(recordedGamePlayers.selfRemoved(eq(RECORDED_GAME_ID), any()))
                    .thenReturn(new LinkedHashSet<>(List.of(63L, 61L, 62L)));
            when(recordedGamePlayers.selfRemoved(eq(RECORDED_SINGLES_ID), any()))
                    .thenReturn(new LinkedHashSet<>(List.of(61L, 60L)));

            assertLeftGame(
                    () -> commands.addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(64L, 63L, 62L, 61L), principal),
                    61L,
                    62L,
                    63L);
            assertLeftGame(
                    () -> commands.addIndividualParticipants(
                            RECORDED_SINGLES_ID, new LinkedHashSet<>(List.of(61L, 60L)), principal),
                    60L,
                    61L);
        }

        @Test
        void selfRemovedCaller_addsThemselves_isDelegated_thenRejoined() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(recordedGamePlayers.selfRemoved(eq(RECORDED_GAME_ID), any()))
                    .thenAnswer(invocation -> invocation.getArgument(1));
            when(recordedGamePlayers.accountsOn(RECORDED_GAME_ID)).thenReturn(Set.of(), Set.of(CALLER_ID));

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            InOrder order = inOrder(gameParticipantService, recordedGamePlayers);
            order.verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
            order.verify(recordedGamePlayers).rejoined(RECORDED_GAME_ID, CALLER_ID);
        }

        @Test
        void unauthorizedCaller_targetingASelfRemovedAccount_forbidden_noLock_noLookup() {
            stubEveryPermission(false);
            when(recordedGamePlayers.selfRemoved(any(), any())).thenReturn(Set.of(60L));
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, principal),
                    () -> commands.addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(60L), principal),
                    () -> commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(60L)), principal),
                    () -> commands.createTeamInstances(List.of(teamRequest(RECORDED_GAME_ID, Set.of(60L))), principal),
                    () -> commands.updateTeamInstance(rosterUpdate(RECORDED_TEAM_1, Set.of(60L)), principal),
                    () -> commands.updateTeamInstances(List.of(rosterUpdate(RECORDED_TEAM_1, Set.of(60L))), principal),
                    () -> commands.addIndividualParticipant(individualRequest(RECORDED_SINGLES_ID, 60L), principal),
                    () -> commands.addIndividualParticipants(RECORDED_SINGLES_ID, Set.of(60L), principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verify(gameRepository, never()).findWithLockById(any());
            verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
            verifyNoInteractions(recordedGamePlayers, followService, gameParticipantService);
        }

        @Test
        void recordedRules_readUnderTheLock() {
            PlaygroundPrincipal editor = TestConstants.principal(EDITOR_ID);
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            metadata = tennisDoubles();

            commands.addUserToTeamInstance(RECORDED_TEAM_1, 60L, editor);

            InOrder order = inOrder(gameRepository, followService, teamInstanceRepository, recordedGamePlayers);
            order.verify(gameRepository).findWithLockById(RECORDED_GAME_ID);
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(EDITOR_ID));
            order.verify(teamInstanceRepository).findRosterRowsByGameId(RECORDED_GAME_ID);
            order.verify(teamInstanceRepository).findGuestCountsByGameId(RECORDED_GAME_ID);
            order.verify(recordedGamePlayers).selfRemoved(RECORDED_GAME_ID, Set.of(60L));
        }

        @Test
        void plannedGame_teamDuplicate_isDelegatedAsToday() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            rosterRows.add(new RosterRow(PLANNED_TEAM_2, GAME_ID, null));

            commands.addUserToTeamInstance(PLANNED_TEAM_2, 50L, principal);

            verify(gameParticipantService).addUserToTeamInstance(PLANNED_TEAM_2, 50L, principal);
            verify(teamInstanceRepository, never()).findRosterRowsByGameId(any());
            verifyNoInteractions(recordedGamePlayers, gameMetadataService);
        }
    }

    @Nested
    class Joined {

        @Test
        void recordedGame_callerJoined_rejoinedAfterTheWrite() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(recordedGamePlayers.accountsOn(RECORDED_GAME_ID)).thenReturn(Set.of(), Set.of(CALLER_ID));

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            InOrder order = inOrder(recordedGamePlayers, gameParticipantService, teamInstanceRepository);
            order.verify(recordedGamePlayers).accountsOn(RECORDED_GAME_ID);
            order.verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
            order.verify(teamInstanceRepository).flush();
            order.verify(recordedGamePlayers).accountsOn(RECORDED_GAME_ID);
            order.verify(recordedGamePlayers).rejoined(RECORDED_GAME_ID, CALLER_ID);
        }

        @ParameterizedTest
        @EnumSource(AddPath.class)
        void recordedGame_callerJoinedThroughEveryAddPath_rejoinedAfterTheWrite(AddPath path) {
            stubEveryPermission(true);
            when(individualParticipantRepository.countByGame_Id(RECORDED_SINGLES_ID))
                    .thenReturn(1L);
            when(recordedGamePlayers.accountsOn(path.gameId)).thenReturn(Set.of(), Set.of(CALLER_ID));

            path.add(commands, principal);

            InOrder order = inOrder(recordedGamePlayers, gameParticipantService, teamInstanceRepository);
            order.verify(recordedGamePlayers).accountsOn(path.gameId);
            path.write(order.verify(gameParticipantService), principal);
            order.verify(teamInstanceRepository).flush();
            order.verify(recordedGamePlayers).accountsOn(path.gameId);
            order.verify(recordedGamePlayers).rejoined(path.gameId, CALLER_ID);
        }

        enum AddPath {
            ADD_INDIVIDUAL_PARTICIPANT(RECORDED_SINGLES_ID) {
                @Override
                void add(UserRosterCommands commands, PlaygroundPrincipal principal) {
                    commands.addIndividualParticipant(individualRequest(RECORDED_SINGLES_ID, CALLER_ID), principal);
                }

                @Override
                void write(GameParticipantService service, PlaygroundPrincipal principal) {
                    service.createIndividualParticipant(any(), eq(principal));
                }
            },
            ADD_INDIVIDUAL_PARTICIPANTS(RECORDED_SINGLES_ID) {
                @Override
                void add(UserRosterCommands commands, PlaygroundPrincipal principal) {
                    commands.addIndividualParticipants(RECORDED_SINGLES_ID, Set.of(CALLER_ID), principal);
                }

                @Override
                void write(GameParticipantService service, PlaygroundPrincipal principal) {
                    service.createIndividualParticipant(any(), eq(principal));
                }
            },
            CREATE_TEAM_INSTANCE(RECORDED_GAME_ID) {
                @Override
                void add(UserRosterCommands commands, PlaygroundPrincipal principal) {
                    commands.createTeamInstance(teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID)), principal);
                }

                @Override
                void write(GameParticipantService service, PlaygroundPrincipal principal) {
                    service.createTeamInstance(any(), eq(principal));
                }
            },
            CREATE_TEAM_INSTANCES(RECORDED_GAME_ID) {
                @Override
                void add(UserRosterCommands commands, PlaygroundPrincipal principal) {
                    commands.createTeamInstances(List.of(teamRequest(RECORDED_GAME_ID, Set.of(CALLER_ID))), principal);
                }

                @Override
                void write(GameParticipantService service, PlaygroundPrincipal principal) {
                    service.createTeamInstances(anyList(), eq(principal));
                }
            },
            UPDATE_TEAM_INSTANCE(RECORDED_GAME_ID) {
                @Override
                void add(UserRosterCommands commands, PlaygroundPrincipal principal) {
                    commands.updateTeamInstance(rosterUpdate(RECORDED_TEAM_1, Set.of(CALLER_ID)), principal);
                }

                @Override
                void write(GameParticipantService service, PlaygroundPrincipal principal) {
                    service.updateTeamInstance(any(), eq(principal));
                }
            },
            UPDATE_TEAM_INSTANCES(RECORDED_GAME_ID) {
                @Override
                void add(UserRosterCommands commands, PlaygroundPrincipal principal) {
                    commands.updateTeamInstances(List.of(rosterUpdate(RECORDED_TEAM_1, Set.of(CALLER_ID))), principal);
                }

                @Override
                void write(GameParticipantService service, PlaygroundPrincipal principal) {
                    service.updateTeamInstances(anyList(), eq(principal));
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
            },
            ADD_USERS_TO_TEAM_INSTANCE(RECORDED_GAME_ID) {
                @Override
                void add(UserRosterCommands commands, PlaygroundPrincipal principal) {
                    commands.addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(CALLER_ID), principal);
                }

                @Override
                void write(GameParticipantService service, PlaygroundPrincipal principal) {
                    service.addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(CALLER_ID), principal);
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
            when(recordedGamePlayers.accountsOn(RECORDED_GAME_ID)).thenReturn(Set.of(), Set.of());

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            verify(gameParticipantService).addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);
            verify(recordedGamePlayers, times(2)).accountsOn(RECORDED_GAME_ID);
            verify(recordedGamePlayers, never()).rejoined(any(), any());
        }

        @Test
        void recordedGame_callerAddsOnlyThemselves_addedGetsNothing() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(recordedGamePlayers.accountsOn(RECORDED_GAME_ID)).thenReturn(Set.of(60L), Set.of(60L, CALLER_ID));

            commands.addUserToTeamInstance(RECORDED_TEAM_1, CALLER_ID, principal);

            verify(recordedGamePlayers).added(RECORDED_GAME_ID, Set.of(CALLER_ID), CALLER_ID);
            verify(followService, never()).blockedAmong(any(), any());
        }

        @Test
        void recordedGame_moveBetweenTeams_addedGetsNothing() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            putOnRecordedTeam(RECORDED_TEAM_1, CALLER_ID);
            putOnRecordedTeam(RECORDED_TEAM_1, 60L);
            when(recordedGamePlayers.accountsOn(RECORDED_GAME_ID))
                    .thenReturn(Set.of(CALLER_ID, 60L), Set.of(CALLER_ID, 60L));

            commands.updateTeamInstances(
                    List.of(
                            rosterUpdate(RECORDED_TEAM_1, Set.of(CALLER_ID)),
                            rosterUpdate(RECORDED_TEAM_2, Set.of(60L))),
                    principal);

            verify(recordedGamePlayers).added(RECORDED_GAME_ID, Set.of(), CALLER_ID);
        }

        @Test
        void recordedGame_requestedButNotWritten_notAdded() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(recordedGamePlayers.accountsOn(RECORDED_GAME_ID)).thenReturn(Set.of(), Set.of());

            commands.addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(60L, 61L), principal);

            verify(gameParticipantService).addUsersToTeamInstance(RECORDED_TEAM_1, Set.of(60L, 61L), principal);
            verify(recordedGamePlayers).added(RECORDED_GAME_ID, Set.of(), CALLER_ID);
            verify(recordedGamePlayers, never())
                    .added(any(), argThat(ids -> ids.contains(60L) || ids.contains(61L)), any());
        }

        @Test
        void plannedGame_selfAdd_neitherReadsNorRejoins() {
            stubEveryPermission(true);
            CreateIndividualParticipantRequest selfRow = individualRequest(GAME_ID, CALLER_ID);

            commands.addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            commands.addIndividualParticipant(selfRow, principal);

            verify(gameParticipantService).addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            verify(gameParticipantService).createIndividualParticipant(selfRow, principal);
            verifyNoInteractions(recordedGamePlayers);
        }
    }

    @Nested
    class GameLock {

        private static final Long GROUP_ID = 45L;

        @Test
        void addUserToTeamInstance_locksParentGameAndTeam_thenReadsTheRoster() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(LEAGUE_TEAM_ID, 60L, principal);

            verifyAuthorizedThenLockedWithTheTeam()
                    .verify(gameParticipantService)
                    .addUserToTeamInstance(LEAGUE_TEAM_ID, 60L, principal);
        }

        @Test
        void addUsersToTeamInstance_locksParentGameAndTeam_thenReadsTheRoster() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUsersToTeamInstance(LEAGUE_TEAM_ID, Set.of(60L), principal);

            verifyAuthorizedThenLockedWithTheTeam()
                    .verify(gameParticipantService)
                    .addUsersToTeamInstance(LEAGUE_TEAM_ID, Set.of(60L), principal);
        }

        private InOrder verifyAuthorizedThenLockedWithTheTeam() {
            InOrder order = inOrder(
                    permissionService,
                    gameWriteGate,
                    gameRepository,
                    teamInstanceRepository,
                    followService,
                    gameParticipantService);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameWriteGate).lockParentsOf(List.of(LEAGUE_GAME_ID));
            order.verify(gameRepository).findWithLockById(LEAGUE_GAME_ID);
            order.verify(teamInstanceRepository).findWithLockById(LEAGUE_TEAM_ID);
            order.verify(teamInstanceRepository).findRosterRowsByIdIn(List.of(LEAGUE_TEAM_ID));
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            return order;
        }

        @Test
        void addIndividualParticipant_locksTheGame() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            CreateIndividualParticipantRequest request = individualRequest(GAME_ID, 60L);

            commands.addIndividualParticipant(request, principal);

            verifyAuthorizedThenLockedThenBlockChecked()
                    .verify(gameParticipantService)
                    .createIndividualParticipant(request, principal);
        }

        @Test
        void createTeamInstance_locksTheGame() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            CreateTeamInstanceRequest request = teamRequest(GAME_ID, Set.of(60L));

            commands.createTeamInstance(request, principal);

            verifyAuthorizedThenLockedThenBlockChecked()
                    .verify(gameParticipantService)
                    .createTeamInstance(request, principal);
        }

        @Test
        void updateTeamInstance_withUserIds_locksParentGameAndTeam_thenReadsTheRoster() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            UpdateTeamInstanceRequest request = rosterUpdate(LEAGUE_TEAM_ID, Set.of(60L));

            commands.updateTeamInstance(request, principal);

            InOrder order = inOrder(
                    permissionService,
                    gameWriteGate,
                    gameRepository,
                    teamInstanceRepository,
                    followService,
                    gameParticipantService);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameWriteGate).lockParentsOf(Set.of(LEAGUE_GAME_ID));
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(Set.of(LEAGUE_GAME_ID));
            order.verify(teamInstanceRepository).findWithLockByIdInOrderByIdAsc(Set.of(LEAGUE_TEAM_ID));
            order.verify(teamInstanceRepository).findRosterRowsByIdIn(Set.of(LEAGUE_TEAM_ID));
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            order.verify(gameParticipantService).updateTeamInstance(request, principal);
        }

        private InOrder verifyAuthorizedThenLockedThenBlockChecked() {
            InOrder order =
                    inOrder(permissionService, gameWriteGate, gameRepository, followService, gameParticipantService);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameWriteGate).lockParentsOf(List.of(GAME_ID));
            order.verify(gameRepository).findWithLockById(GAME_ID);
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
            return order;
        }

        @Test
        void theOtherSingleGamePaths_lockTheGameOnceEach() {
            stubEveryPermission(true);

            commands.addIndividualParticipants(GAME_ID, Set.of(60L, 61L), principal);
            commands.createTeamInstances(List.of(teamRequest(GAME_ID, Set.of(60L))), principal);
            commands.addUsersToTeamInstance(TEAM_ID, Set.of(60L), principal);

            verify(gameWriteGate, times(3)).lockParentsOf(List.of(GAME_ID));
            verify(gameRepository, times(3)).findWithLockById(GAME_ID);
            verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
        }

        @Test
        void addUserToTeamInstance_gameGoneAtTheLock_teamNotFound_withTheTeamIdOnly() {
            stubEveryPermission(true);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameRepository.findWithLockByIdInOrderByIdAsc(Set.of(GAME_ID))).thenReturn(List.of());

            List<ThrowingCallable> teamPaths = List.of(
                    () -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal),
                    () -> commands.addUsersToTeamInstance(TEAM_ID, Set.of(60L), principal),
                    () -> commands.updateTeamInstance(rosterUpdate(TEAM_ID, Set.of(60L)), principal));
            for (ThrowingCallable call : teamPaths) {
                assertThatThrownBy(call)
                        .isInstanceOf(ResourceNotFoundException.class)
                        .hasMessage(new ResourceNotFoundException(TEAM_INSTANCE, "id", TEAM_ID).getMessage());
            }
            verifyNoInteractions(followService, gameParticipantService);
        }

        @Test
        void addIndividualParticipant_gameGoneAtTheLock_gameNotFound() {
            stubEveryPermission(true);
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());

            List<ThrowingCallable> gamePaths = List.of(
                    () -> commands.addIndividualParticipant(individualRequest(GAME_ID, 60L), principal),
                    () -> commands.addIndividualParticipants(GAME_ID, Set.of(60L), principal),
                    () -> commands.createTeamInstance(teamRequest(GAME_ID, Set.of(60L)), principal),
                    () -> commands.createTeamInstances(List.of(teamRequest(GAME_ID, Set.of(60L))), principal));
            for (ThrowingCallable call : gamePaths) {
                assertThatThrownBy(call)
                        .isInstanceOf(ResourceNotFoundException.class)
                        .hasMessage(new ResourceNotFoundException("game", "id", GAME_ID).getMessage());
            }
            verifyNoInteractions(followService, gameParticipantService);
        }

        @Test
        void updateTeamInstances_locksParentsThenAllGamesInIdOrder() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            games.put(7L, new AuthRow(7L, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, null, null));
            games.put(3L, new AuthRow(3L, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, null, null));
            games.put(5L, new AuthRow(5L, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, GROUP_ID, null));
            rosterRows.add(new RosterRow(700L, 7L, null));
            rosterRows.add(new RosterRow(300L, 3L, null));
            rosterRows.add(new RosterRow(500L, 5L, null));
            for (Long gameId : List.of(3L, 5L, 7L)) {
                when(gameOwnershipResolver.resolve(gameId)).thenReturn(new GameOwnership(OWNER_ID, List.of()));
            }
            List<UpdateTeamInstanceRequest> requests = List.of(
                    rosterUpdate(700L, Set.of(60L)), rosterUpdate(300L, Set.of(61L)), rosterUpdate(500L, Set.of(62L)));

            commands.updateTeamInstances(requests, principal);

            InOrder order =
                    inOrder(permissionService, gameWriteGate, gameRepository, followService, gameParticipantService);
            order.verify(permissionService).hasPermission(any(PermissionPrincipal.class), anyList());
            order.verify(gameWriteGate).lockParentsOf(Set.of(3L, 5L, 7L));
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(Set.of(3L, 5L, 7L));
            order.verify(followService).blockedAmong(Set.of(60L, 61L, 62L), Set.of(CALLER_ID));
            order.verify(gameParticipantService).updateTeamInstances(requests, principal);
            verify(gameRepository, never()).findWithLockById(any());
        }

        @Test
        void updateTeamInstances_teamGoneAtTheLockedRosterRead_teamNotFound_withoutTheService() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            when(teamInstanceRepository.findRosterRowsByIdIn(anyCollection()))
                    .thenReturn(
                            List.of(new RosterRow(TEAM_ID, GAME_ID, 50L), new RosterRow(PLANNED_TEAM_2, GAME_ID, 51L)))
                    .thenReturn(List.of(new RosterRow(TEAM_ID, GAME_ID, 50L)));

            assertNotFound(
                    () -> commands.updateTeamInstances(
                            List.of(rosterUpdate(TEAM_ID, Set.of(60L)), rosterUpdate(PLANNED_TEAM_2, Set.of(61L))),
                            principal),
                    TEAM_INSTANCE,
                    PLANNED_TEAM_2);

            verifyNoInteractions(followService, gameParticipantService);
        }

        @Test
        void blockCheck_rosterChangedBeforeTheLock_usesTheLockedRoster() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(teamInstanceRepository.findRosterRowsByIdIn(List.of(TEAM_ID)))
                    .thenReturn(List.of(new RosterRow(TEAM_ID, GAME_ID, 50L), new RosterRow(TEAM_ID, GAME_ID, 60L)))
                    .thenReturn(List.of(new RosterRow(TEAM_ID, GAME_ID, 50L)));
            when(followService.blockedAmong(Set.of(60L), Set.of(CALLER_ID))).thenReturn(Set.of(60L));

            assertNotAddable(() -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal), 60L);
            InOrder order = inOrder(gameRepository, teamInstanceRepository, followService);
            order.verify(teamInstanceRepository).findRosterRowsByIdIn(List.of(TEAM_ID));
            order.verify(gameRepository).findWithLockById(GAME_ID);
            order.verify(teamInstanceRepository).findRosterRowsByIdIn(List.of(TEAM_ID));
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
        }

        @Test
        void recordedBranch_readsIsRecordedFromTheLockedGame() {
            stubEveryPermission(true);
            Game recordedSinceTheRead = lockedGame(
                    new AuthRow(GAME_ID, GameStatus.COMPLETE, GameVisibility.PUBLIC, null, null, RECORDED_AT));
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(recordedSinceTheRead));
            rosterRows.add(new RosterRow(PLANNED_TEAM_2, GAME_ID, 60L));
            when(individualParticipantRepository.findUserIdsByGameId(GAME_ID)).thenReturn(Set.of(60L));

            assertInvalidInput(
                    () -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal), "userId", "DUPLICATE_PLAYER");
            assertInvalidInput(
                    () -> commands.addIndividualParticipant(individualRequest(GAME_ID, 60L), principal),
                    "userId",
                    "DUPLICATE_PLAYER");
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
            commands.addIndividualParticipant(individualRequest(leagueGameId, 60L), principal);
            commands.addIndividualParticipant(individualRequest(groupGameId, 60L), principal);

            verify(teamInstanceRepository).findRosterRowsByGameId(leagueGameId);
            verify(teamInstanceRepository).findRosterRowsByGameId(groupGameId);
            verify(individualParticipantRepository).countByGame_Id(leagueGameId);
            verify(individualParticipantRepository).countByGame_Id(groupGameId);
            verify(recordedGamePlayers, times(2)).added(eq(leagueGameId), any(), eq(CALLER_ID));
            verify(recordedGamePlayers, times(2)).added(eq(groupGameId), any(), eq(CALLER_ID));
            verify(gameRepository, times(2)).findWithLockById(leagueGameId);
            verify(gameRepository, times(2)).findWithLockById(groupGameId);
        }

        @Test
        void unauthorizedCaller_takesNoGameLock() {
            stubEveryPermission(false);
            List<ThrowingCallable> calls = List.of(
                    () -> commands.addIndividualParticipant(individualRequest(GAME_ID, 60L), principal),
                    () -> commands.addIndividualParticipants(GAME_ID, Set.of(60L), principal),
                    () -> commands.createTeamInstance(teamRequest(GAME_ID, Set.of(60L)), principal),
                    () -> commands.createTeamInstances(List.of(teamRequest(GAME_ID, Set.of(60L))), principal),
                    () -> commands.updateTeamInstance(rosterUpdate(TEAM_ID, Set.of(60L)), principal),
                    () -> commands.updateTeamInstances(List.of(rosterUpdate(TEAM_ID, Set.of(60L))), principal),
                    () -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal),
                    () -> commands.addUsersToTeamInstance(TEAM_ID, Set.of(60L), principal));

            for (ThrowingCallable call : calls) {
                assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
            }
            verify(gameRepository, never()).findWithLockById(any());
            verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
            verifyNoInteractions(gameWriteGate);
        }

        @Test
        void updateTeamInstance_scoreOnly_isCheckedThenDelegated_withoutAdmissionOrLock() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            UpdateTeamInstanceRequest score = new UpdateTeamInstanceRequest();
            score.setId(TEAM_ID);
            score.setMetadata(ArgumentValue.ofNullable(new ParticipantMetadataInputGraphQLDto(
                    null, new BasketballParticipantMetadataInputGraphQLDto(5), null, null, null, null)));

            commands.updateTeamInstance(score, principal);
            commands.updateTeamInstances(List.of(score), principal);

            assertThat(checked).extracting(PermissionResource::getId).containsExactly("10", "10");
            verify(gameRepository, never()).findWithLockById(any());
            verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
            verifyNoInteractions(gameWriteGate, followService);
            verify(gameParticipantService).updateTeamInstance(score, principal);
            verify(gameParticipantService).updateTeamInstances(List.of(score), principal);
        }

        @Test
        void rosterCleared_authorized_isCheckedThenDelegated_withoutAdmissionOrLock() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            UpdateTeamInstanceRequest clearRoster = rosterCleared(TEAM_ID);

            commands.updateTeamInstance(clearRoster, principal);
            commands.updateTeamInstances(List.of(clearRoster), principal);

            InOrder order = inOrder(permissionService, gameParticipantService);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameParticipantService).updateTeamInstance(clearRoster, principal);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameParticipantService).updateTeamInstances(List.of(clearRoster), principal);
            assertThat(checked).extracting(PermissionResource::getId).containsExactly("10", "10");
            verify(gameRepository, never()).findWithLockById(any());
            verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
            verifyNoInteractions(gameWriteGate, followService);
        }

        @Test
        void rosterCleared_unauthorized_isDeniedBeforeAnyLockOrTheService() {
            stubEveryPermission(false);

            for (Long teamId : List.of(TEAM_ID, LEAGUE_TEAM_ID)) {
                assertDenied(
                        () -> commands.updateTeamInstance(rosterCleared(teamId), principal),
                        "User cannot UPDATE on team-instance");
                assertDenied(
                        () -> commands.updateTeamInstances(List.of(rosterCleared(teamId)), principal),
                        BATCH_UPDATE_DENIED);
            }
            verifyNoInteractions(gameWriteGate, followService);
        }

        @Test
        void rosterCleared_missingTeam_notFound_withoutTheService() {
            assertNotFound(() -> commands.updateTeamInstance(rosterCleared(98L), principal), TEAM_INSTANCE, 98L);
            assertNotFound(
                    () -> commands.updateTeamInstances(List.of(rosterCleared(98L)), principal), TEAM_INSTANCE, 98L);
            verifyNoInteractions(permissionService, gameParticipantService, gameWriteGate);
        }

        @Test
        void updateTeamInstances_blockCheck_rosterChangedBeforeTheLock_usesTheLockedRoster() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            when(teamInstanceRepository.findRosterRowsByIdIn(List.of(TEAM_ID)))
                    .thenReturn(List.of(new RosterRow(TEAM_ID, GAME_ID, 50L), new RosterRow(TEAM_ID, GAME_ID, 60L)));
            when(teamInstanceRepository.findRosterRowsByIdIn(Set.of(TEAM_ID)))
                    .thenReturn(List.of(new RosterRow(TEAM_ID, GAME_ID, 50L)));
            when(followService.blockedAmong(Set.of(60L), Set.of(CALLER_ID))).thenReturn(Set.of(60L));

            assertNotAddable(
                    () -> commands.updateTeamInstances(List.of(rosterUpdate(TEAM_ID, Set.of(50L, 60L))), principal),
                    60L);
            InOrder order = inOrder(gameRepository, teamInstanceRepository, followService);
            order.verify(teamInstanceRepository).findRosterRowsByIdIn(List.of(TEAM_ID));
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(Set.of(GAME_ID));
            order.verify(teamInstanceRepository).findWithLockByIdInOrderByIdAsc(Set.of(TEAM_ID));
            order.verify(teamInstanceRepository).findRosterRowsByIdIn(Set.of(TEAM_ID));
            order.verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID));
        }

        @Test
        void updateTeamInstances_recordedBranch_readsIsRecordedFromTheLockedGame() {
            stubEveryPermission(true);
            Game recordedSinceTheRead = lockedGame(
                    new AuthRow(GAME_ID, GameStatus.COMPLETE, GameVisibility.PUBLIC, null, null, RECORDED_AT));
            when(gameRepository.findWithLockByIdInOrderByIdAsc(Set.of(GAME_ID)))
                    .thenReturn(List.of(recordedSinceTheRead));
            rosterRows.add(new RosterRow(PLANNED_TEAM_2, GAME_ID, 60L));

            assertInvalidInput(
                    () -> commands.updateTeamInstances(
                            List.of(rosterUpdate(TEAM_ID, Set.of(50L, 51L, 60L))), principal),
                    "userIds",
                    "DUPLICATE_PLAYER");
        }

        @Test
        void teamGoneAtTheLockedRosterRead_teamNotFound_withTheCallersTeamId() {
            stubEveryPermission(true);
            List<TeamRosterRow> beforeTheLock = List.of(new RosterRow(TEAM_ID, GAME_ID, 50L));
            when(teamInstanceRepository.findRosterRowsByIdIn(List.of(TEAM_ID)))
                    .thenReturn(beforeTheLock)
                    .thenReturn(List.of())
                    .thenReturn(beforeTheLock)
                    .thenReturn(List.of())
                    .thenReturn(beforeTheLock);
            when(teamInstanceRepository.findRosterRowsByIdIn(Set.of(TEAM_ID))).thenReturn(List.of());

            List<ThrowingCallable> teamPaths = List.of(
                    () -> commands.addUserToTeamInstance(TEAM_ID, 60L, principal),
                    () -> commands.addUsersToTeamInstance(TEAM_ID, Set.of(60L), principal),
                    () -> commands.updateTeamInstance(rosterUpdate(TEAM_ID, Set.of(60L)), principal));
            for (ThrowingCallable call : teamPaths) {
                assertThatThrownBy(call)
                        .isInstanceOf(ResourceNotFoundException.class)
                        .hasMessage(new ResourceNotFoundException(TEAM_INSTANCE, "id", TEAM_ID).getMessage());
            }
            verify(gameRepository, times(2)).findWithLockById(GAME_ID);
            verify(gameRepository).findWithLockByIdInOrderByIdAsc(Set.of(GAME_ID));
            verifyNoInteractions(followService, gameParticipantService);
        }
    }

    private static Game lockedGame(GameAuthRow row) {
        Game game = new Game();
        game.setId(row.getId());
        game.setGameStatus(row.getGameStatus());
        game.setVisibility(row.getVisibility());
        game.setLeagueId(row.getLeagueId());
        game.setGroupId(row.getGroupId());
        game.setResultRecordedAt(row.getResultRecordedAt());
        return game;
    }

    private void assertNotAddable(ThrowingCallable call, Long... userIds) {
        assertThatThrownBy(call).isInstanceOfSatisfying(PlayerNotAddableException.class, e -> {
            assertThat(e.getUserIds()).containsExactly(userIds);
            assertThat(e).hasMessage("These accounts can't be added to this game.");
        });
        verifyNoInteractions(gameParticipantService);
    }

    private void assertInvalidInput(ThrowingCallable call, String field, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(InvalidInputException.class, e -> {
            assertThat(e.getField()).isEqualTo(field);
            assertThat(e.getCode()).isEqualTo(code);
        });
        verifyNoInteractions(gameParticipantService);
    }

    private void assertLeftGame(ThrowingCallable call, Long... userIds) {
        assertThatThrownBy(call).isInstanceOfSatisfying(PlayerLeftGameException.class, e -> {
            assertThat(e.getUserIds()).containsExactly(userIds);
            assertThat(e).hasMessage("These accounts removed themselves from this game.");
        });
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
        TennisGameMetadata tennis = new TennisGameMetadata();
        tennis.setFormat(TennisFormat.DOUBLES);
        return tennis;
    }

    private void assertDenied(ThrowingCallable call, String text) {
        assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class).hasMessage(text);
        verifyNoInteractions(gameParticipantService);
        verify(gameRepository, never()).findWithLockById(any());
        verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
        verify(gameRepository, never()).findById(any());
        verify(gameRepository, never()).findAllById(any());
        verify(teamInstanceRepository, never()).findWithLockById(any());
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
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(invocation -> {
                    List<PermissionActionsOnResource> requests = invocation.getArgument(1);
                    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> results = new HashMap<>();
                    for (PermissionActionsOnResource request : requests) {
                        checked.add(request.getResource());
                        results.put(request.getResource(), answer);
                    }
                    return results;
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

    private static UpdateTeamInstanceRequest rosterUpdate(Long teamId, Set<Long> userIds) {
        UpdateTeamInstanceRequest request = new UpdateTeamInstanceRequest();
        request.setId(teamId);
        request.setUserIds(ArgumentValue.ofNullable(userIds));
        return request;
    }

    private static UpdateTeamInstanceRequest rosterCleared(Long teamId) {
        return rosterUpdate(teamId, null);
    }

    private static UpdateTeamInstanceRequest renameUpdate(Long teamId) {
        UpdateTeamInstanceRequest request = new UpdateTeamInstanceRequest();
        request.setId(teamId);
        request.setName(ArgumentValue.ofNullable("Renamed"));
        return request;
    }

    private static UpdateTeamInstanceRequest scoreUpdate(Long teamId) {
        UpdateTeamInstanceRequest request = new UpdateTeamInstanceRequest();
        request.setId(teamId);
        request.setMetadata(ArgumentValue.ofNullable(new ParticipantMetadataInputGraphQLDto(
                null, new BasketballParticipantMetadataInputGraphQLDto(5), null, null, null, null)));
        return request;
    }

    private static UpdateTeamInstanceRequest emptyUpdate(Long teamId) {
        UpdateTeamInstanceRequest request = new UpdateTeamInstanceRequest();
        request.setId(teamId);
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

    private record RosterRow(Long getTeamInstanceId, Long getGameId, Long getUserId) implements TeamRosterRow {}

    private record GuestCount(Long getTeamInstanceId, Long getGuestCount) implements TeamGuestCount {}
}
