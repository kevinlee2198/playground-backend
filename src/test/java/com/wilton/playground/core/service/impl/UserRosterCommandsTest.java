package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameReadOnlyException;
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
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.exception.PlayerNotAddableException;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.TeamRosterRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.user.service.FollowService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.security.access.AccessDeniedException;

class UserRosterCommandsTest {

    private static final Long CALLER_ID = 7L;
    private static final Long EDITOR_ID = 8L;
    private static final Long GAME_ID = 1L;
    private static final Long LEAGUE_GAME_ID = 2L;
    private static final Long LEAGUE_ID = 40L;
    private static final Long OWNER_ID = 100L;
    private static final Long LEAGUE_GAME_OWNER_ID = 200L;
    /** On {@link #GAME_ID}, with members 50 and 51. */
    private static final Long TEAM_ID = 10L;
    /** On {@link #LEAGUE_GAME_ID}, with no members. */
    private static final Long LEAGUE_TEAM_ID = 11L;
    /** A game with no auth row, as when it is deleted after its team's row was read. */
    private static final Long VANISHED_GAME_ID = 3L;
    /** On {@link #VANISHED_GAME_ID}; its roster row is added by the tests that need it. */
    private static final Long VANISHED_GAME_TEAM_ID = 12L;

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
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameInviteeResolver gameInviteeResolver;

    @Mock
    private PermissionService permissionService;

    @Mock
    private FollowService followService;

    private UserRosterCommands commands;

    private final PlaygroundPrincipal principal = TestConstants.principal(CALLER_ID);
    private final Map<Long, GameAuthRow> games = new HashMap<>();
    private final List<TeamRosterRow> rosterRows = new ArrayList<>();
    /** Every resource sent to Cerbos, single or batched, in order. */
    private final List<PermissionResource> checked = new ArrayList<>();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        commands = new UserRosterCommands(
                gameParticipantService,
                gameRepository,
                teamInstanceRepository,
                gameOwnershipResolver,
                gameInviteeResolver,
                new GamePermissionPrincipals(userId -> new GroupAccess(Set.of(), Set.of()), userId -> Set.of()),
                permissionService,
                followService);

        games.put(GAME_ID, new AuthRow(GAME_ID, GameStatus.SCHEDULED, GameVisibility.PUBLIC, null, null));
        games.put(
                LEAGUE_GAME_ID,
                new AuthRow(LEAGUE_GAME_ID, GameStatus.SCHEDULED, GameVisibility.PUBLIC, LEAGUE_ID, null));
        rosterRows.add(new RosterRow(TEAM_ID, GAME_ID, 50L));
        rosterRows.add(new RosterRow(TEAM_ID, GAME_ID, 51L));
        rosterRows.add(new RosterRow(LEAGUE_TEAM_ID, LEAGUE_GAME_ID, null));

        when(gameRepository.findAuthRowsByIdIn(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return ids.stream().map(games::get).filter(Objects::nonNull).toList();
        });
        when(teamInstanceRepository.findRosterRowsByIdIn(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return rosterRows.stream()
                    .filter(row -> ids.contains(row.getTeamInstanceId()))
                    .toList();
        });
        when(gameOwnershipResolver.resolve(GAME_ID)).thenReturn(new GameOwnership(OWNER_ID, List.of()));
        when(gameOwnershipResolver.resolve(LEAGUE_GAME_ID))
                .thenReturn(new GameOwnership(LEAGUE_GAME_OWNER_ID, List.of()));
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

        /** Guard: an empty team's one row carries a null user, which is not a roster member. */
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

        /** Guard. */
        @Test
        void updateTeamInstance_withoutUserIds_delegatesWithoutAnyCheckOrRead() {
            UpdateTeamInstanceRequest rename = renameUpdate(TEAM_ID);
            UpdateTeamInstanceRequest clearRoster = new UpdateTeamInstanceRequest();
            clearRoster.setId(TEAM_ID);
            clearRoster.setUserIds(ArgumentValue.ofNullable(null));

            commands.updateTeamInstance(rename, principal);
            commands.updateTeamInstance(clearRoster, principal);

            verifyNoInteractions(permissionService, gameRepository, teamInstanceRepository);
            verify(gameParticipantService).updateTeamInstance(rename, principal);
            verify(gameParticipantService).updateTeamInstance(clearRoster, principal);
        }

        /** Guard. */
        @Test
        void updateTeamInstances_withoutUserIds_delegatesWithoutAnyCheckOrRead() {
            List<UpdateTeamInstanceRequest> requests = List.of(renameUpdate(TEAM_ID));

            commands.updateTeamInstances(requests, principal);

            verifyNoInteractions(permissionService, gameRepository, teamInstanceRepository);
            verify(gameParticipantService).updateTeamInstances(requests, principal);
        }

        /** Guard (M2: today's empty response). */
        @Test
        void updateTeamInstances_withUserIds_noTeamFound_delegatesWithoutCheck() {
            List<UpdateTeamInstanceRequest> requests =
                    List.of(rosterUpdate(98L, Set.of(60L)), rosterUpdate(99L, Set.of(61L)));

            commands.updateTeamInstances(requests, principal);

            verifyNoInteractions(permissionService);
            verify(gameRepository, never()).findAuthRowsByIdIn(anyCollection());
            verify(gameParticipantService).updateTeamInstances(requests, principal);
        }

        /** A game deleted between the team read and the game read: the team counts as missing, as the service skips it. */
        @Test
        void updateTeamInstances_onlyTeamWhoseGameVanished_delegatesWithoutCheck() {
            rosterRows.add(new RosterRow(VANISHED_GAME_TEAM_ID, VANISHED_GAME_ID, 52L));
            List<UpdateTeamInstanceRequest> requests = List.of(rosterUpdate(VANISHED_GAME_TEAM_ID, Set.of(60L)));

            commands.updateTeamInstances(requests, principal);

            verifyNoInteractions(permissionService);
            verify(gameParticipantService).updateTeamInstances(requests, principal);
        }

        @Test
        void updateTeamInstances_teamWhoseGameVanished_isSkipped_theOthersAreChecked() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            rosterRows.add(new RosterRow(VANISHED_GAME_TEAM_ID, VANISHED_GAME_ID, 52L));
            List<UpdateTeamInstanceRequest> requests =
                    List.of(rosterUpdate(VANISHED_GAME_TEAM_ID, Set.of(60L)), rosterUpdate(TEAM_ID, Set.of(61L)));

            commands.updateTeamInstances(requests, principal);

            assertThat(checked).extracting(PermissionResource::getId).containsExactly("10");
            verify(gameParticipantService).updateTeamInstances(requests, principal);
        }

        /** The single-team paths answer as today for a team that does not exist: TeamInstanceNotFoundError. */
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
        void updateTeamInstances_acrossTwoGames_eachResourceCarriesItsGamesOwner_andItsTeamId() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            List<UpdateTeamInstanceRequest> requests = List.of(
                    rosterUpdate(TEAM_ID, Set.of(60L)), rosterUpdate(98L, Set.of(62L)), emptyUpdate(LEAGUE_TEAM_ID));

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

        /** Guard: the service answers an empty batch with an empty list, as today. */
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
        void editorAdds_checksAgainstCallerAndOwner() {
            PlaygroundPrincipal editor = TestConstants.principal(EDITOR_ID);
            stubPermission(PlaygroundResourceAction.CREATE, true);
            CreateIndividualParticipantRequest request = individualRequest(GAME_ID, 30L);

            commands.addIndividualParticipant(request, editor);

            verify(followService).blockedAmong(Set.of(30L), Set.of(EDITOR_ID, OWNER_ID));
            verify(gameParticipantService).createIndividualParticipant(request, editor);
        }

        /** The teamInstances arm of addGameParticipants: one query over every team's accounts, minus the caller. */
        @Test
        void createTeamInstances_oneQueryOverEveryTeamsAccounts_refusesTheBlockedOne_delegatesNothing() {
            stubPermission(PlaygroundResourceAction.CREATE, true);
            when(followService.blockedAmong(Set.of(30L, 31L, 32L), Set.of(CALLER_ID, OWNER_ID)))
                    .thenReturn(Set.of(32L));
            List<CreateTeamInstanceRequest> requests =
                    List.of(teamRequest(GAME_ID, Set.of(30L, 31L)), teamRequest(GAME_ID, Set.of(31L, 32L, CALLER_ID)));

            assertNotAddable(() -> commands.createTeamInstances(requests, principal), 32L);
            verify(followService).blockedAmong(Set.of(30L, 31L, 32L), Set.of(CALLER_ID, OWNER_ID));
            verifyNoMoreInteractions(followService);
        }

        /** Guard: a batch update whose only roster is cleared adds nobody, so it runs no query and still delegates. */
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
            when(followService.blockedAmong(Set.of(31L, 32L, 33L), Set.of(CALLER_ID, OWNER_ID)))
                    .thenReturn(new LinkedHashSet<>(List.of(33L, 31L)));

            assertNotAddable(
                    () -> commands.addIndividualParticipants(
                            GAME_ID, new LinkedHashSet<>(List.of(33L, 32L, 31L)), principal),
                    31L,
                    33L);
        }

        @Test
        void selfAdd_runsNoBlockQuery() {
            stubEveryPermission(true);

            commands.addUserToTeamInstance(TEAM_ID, CALLER_ID, principal);
            commands.addUsersToTeamInstance(TEAM_ID, Set.of(CALLER_ID), principal);
            commands.addIndividualParticipant(individualRequest(GAME_ID, CALLER_ID), principal);
            commands.addIndividualParticipants(GAME_ID, Set.of(CALLER_ID), principal);
            commands.createTeamInstance(teamRequest(GAME_ID, Set.of(CALLER_ID)), principal);

            verifyNoInteractions(followService);
        }

        @Test
        void addUser_excludesTheCurrentRoster() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);

            commands.addUserToTeamInstance(TEAM_ID, 50L, principal);
            commands.addUsersToTeamInstance(TEAM_ID, Set.of(50L, 51L, 60L), principal);

            verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID, OWNER_ID));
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

            verify(followService).blockedAmong(Set.of(60L), Set.of(CALLER_ID, OWNER_ID));
            verifyNoMoreInteractions(followService);
            verify(gameParticipantService).updateTeamInstance(replace, principal);
            verify(gameParticipantService).updateTeamInstance(keep, principal);
            verify(gameParticipantService).updateTeamInstance(clear, principal);
        }

        /**
         * One query per game, each against that game's owner; a repeated team is checked on the union of its new
         * accounts against the roster before the batch; unknown teams are skipped; one error lists every refused id.
         */
        @Test
        void updateTeamInstances_acrossTwoGames_oneQueryPerGame_withEachOwner() {
            stubPermission(PlaygroundResourceAction.UPDATE, true);
            when(followService.blockedAmong(Set.of(60L, 63L), Set.of(CALLER_ID, OWNER_ID)))
                    .thenReturn(Set.of(63L));
            when(followService.blockedAmong(Set.of(61L, 62L), Set.of(CALLER_ID, LEAGUE_GAME_OWNER_ID)))
                    .thenReturn(Set.of(61L));
            List<UpdateTeamInstanceRequest> requests = List.of(
                    rosterUpdate(TEAM_ID, Set.of(50L, 60L)),
                    rosterUpdate(LEAGUE_TEAM_ID, Set.of(61L, 62L)),
                    rosterUpdate(TEAM_ID, Set.of(51L, 63L)),
                    rosterUpdate(98L, Set.of(64L)));

            assertNotAddable(() -> commands.updateTeamInstances(requests, principal), 61L, 63L);
            verify(followService).blockedAmong(Set.of(60L, 63L), Set.of(CALLER_ID, OWNER_ID));
            verify(followService).blockedAmong(Set.of(61L, 62L), Set.of(CALLER_ID, LEAGUE_GAME_OWNER_ID));
            verifyNoMoreInteractions(followService);
        }

        /** Every routed add, denied while the target is blocked: the same AccessDenied, and no block query. */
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

        /**
         * The block step runs before the delegate's read-only gate: a blocked account is refused as not addable, and an
         * unblocked one still gets the read-only answer.
         */
        @Test
        void archivedParent_blockedAccount_refusedBeforeTheReadOnlyGate() {
            stubPermission(PlaygroundResourceAction.ADD_USER, true);
            when(followService.blockedAmong(Set.of(60L), Set.of(CALLER_ID, LEAGUE_GAME_OWNER_ID)))
                    .thenReturn(Set.of(60L));
            when(gameParticipantService.addUserToTeamInstance(eq(LEAGUE_TEAM_ID), any(), eq(principal)))
                    .thenThrow(new GameReadOnlyException(LEAGUE_GAME_ID));

            assertNotAddable(() -> commands.addUserToTeamInstance(LEAGUE_TEAM_ID, 60L, principal), 60L);
            assertThatThrownBy(() -> commands.addUserToTeamInstance(LEAGUE_TEAM_ID, 61L, principal))
                    .isInstanceOf(GameReadOnlyException.class);
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /** Refused as not addable, listing exactly {@code userIds} in that order, and nothing was delegated. */
    private void assertNotAddable(ThrowingCallable call, Long... userIds) {
        assertThatThrownBy(call).isInstanceOfSatisfying(PlayerNotAddableException.class, e -> {
            assertThat(e.getUserIds()).containsExactly(userIds);
            assertThat(e).hasMessage("These accounts can't be added to this game.");
        });
        verifyNoInteractions(gameParticipantService);
    }

    /** The call is refused with {@code text}, and nothing was locked, loaded or written. */
    private void assertDenied(ThrowingCallable call, String text) {
        assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class).hasMessage(text);
        verifyNoInteractions(gameParticipantService);
        verify(gameRepository, never()).findWithLockById(any());
        verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
        verify(gameRepository, never()).findById(any());
        verify(gameRepository, never()).findAllById(any());
        verify(teamInstanceRepository, never()).findWithLockAndRosterById(any());
    }

    private static void assertNotFound(ThrowingCallable call, String resourceName, Long id) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResourceNotFoundException.class, e -> {
            assertThat(e.getResourceName()).isEqualTo(resourceName);
            assertThat(e.getFieldValue()).isEqualTo(id);
        });
    }

    /** Answers every single and batched check for {@code action} with {@code allowed}, recording each resource. */
    private void stubPermission(PlaygroundResourceAction action, boolean allowed) {
        stubPermissions(Map.of(action, allowed));
    }

    /** Answers every single and batched check, for any action, with {@code allowed}. */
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

    /** A roster replacement of {@code teamId}; every other field omitted. */
    private static UpdateTeamInstanceRequest rosterUpdate(Long teamId, Set<Long> userIds) {
        UpdateTeamInstanceRequest request = new UpdateTeamInstanceRequest();
        request.setId(teamId);
        request.setUserIds(ArgumentValue.ofNullable(userIds));
        return request;
    }

    /** A rename of {@code teamId}; every other field omitted. */
    private static UpdateTeamInstanceRequest renameUpdate(Long teamId) {
        UpdateTeamInstanceRequest request = new UpdateTeamInstanceRequest();
        request.setId(teamId);
        request.setName(ArgumentValue.ofNullable("Renamed"));
        return request;
    }

    /** An update of {@code teamId} with every field omitted. */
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

    /** The projections, with their components named after the interfaces' accessors. */
    private record AuthRow(
            Long getId, GameStatus getGameStatus, GameVisibility getVisibility, Long getLeagueId, Long getGroupId)
            implements GameAuthRow {}

    private record RosterRow(Long getTeamInstanceId, Long getGameId, Long getUserId) implements TeamRosterRow {}
}
