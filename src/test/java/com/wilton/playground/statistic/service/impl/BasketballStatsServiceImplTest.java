package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.parentLock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameResultPresence;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.service.BasketballStatsService;
import com.wilton.playground.statistic.service.dto.BasketballStatsSaveRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.EntityManager;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.security.access.AccessDeniedException;

class BasketballStatsServiceImplTest {

    private BasketballStatsService service;

    private BasketballStatsServiceImpl spiedService;

    @Mock
    private BasketballStatsRepository basketballStatsRepository;

    @Mock
    private GameService gameService;

    @Mock
    private GameParticipantService gameParticipantService;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameParticipantUserIdResolver gameParticipantUserIdResolver;

    @Mock
    private BlockedUserContext blockedUserContext;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private EntityManager entityManager;

    @Mock
    private PlanResourcesResult plan;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameResultPresence gameResultPresence;

    @Mock
    private AdvisoryLock advisoryLock;

    @BeforeEach
    void setUp() throws Exception {
        MockitoAnnotations.openMocks(this);
        when(gameWriteGate.lockParentsOf(anyCollection()))
                .thenAnswer(inv -> GameParentLocks.writable(inv.getArgument(0)));
        BasketballStatsServiceImpl impl = new BasketballStatsServiceImpl(
                basketballStatsRepository,
                gameService,
                gameParticipantService,
                playgroundUserRepository,
                gameEventPublisher,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver,
                new GamePermissionPrincipals(userId -> new GroupAccess(Set.of(), Set.of()), userId -> Set.of()),
                gameWriteGate,
                gameResultPresence,
                advisoryLock);
        Field emField = BasketballStatsServiceImpl.class.getDeclaredField("entityManager");
        emField.setAccessible(true);
        emField.set(impl, entityManager);
        spiedService = spy(impl);
        service = spiedService;
    }

    @Nested
    class GetStats {

        @Test
        void alwaysAllowed_returnsStatsFromRepository() {

            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            BasketballStats stats = createStats(100L, createGame(1L, StatEntryMode.OPEN, false), createUser(10L));
            Window<BasketballStats> expectedWindow = Window.from(List.of(stats), i -> ScrollPosition.offset(), false);
            when(basketballStatsRepository.findBy(any(Specification.class), any()))
                    .thenReturn(expectedWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

            Window<BasketballStats> result =
                    service.getStats(Set.of(1L), Set.of(), scrollable, TestConstants.principal(1L), blockedUserContext);

            assertEquals(1, result.getContent().size());
        }

        @Test
        void alwaysDenied_returnsEmptyWindow() {

            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

            Window<BasketballStats> result =
                    service.getStats(Set.of(1L), Set.of(), scrollable, TestConstants.principal(1L), blockedUserContext);

            assertTrue(result.getContent().isEmpty());
        }

        @Test
        void conditional_throwsIllegalStateException() {

            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(false);
            when(plan.getCondition()).thenReturn(java.util.Optional.empty());
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

            assertThrows(
                    IllegalStateException.class,
                    () -> service.getStats(
                            Set.of(1L), Set.of(), scrollable, TestConstants.principal(1L), blockedUserContext));
        }

        @Test
        void emptyGameAndUserIds_returnsEmptyWindow() {
            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

            Window<BasketballStats> result =
                    service.getStats(Set.of(), Set.of(), scrollable, TestConstants.principal(1L), null);

            assertTrue(result.getContent().isEmpty());
            verify(permissionService, never()).planResources(any(), any(), any());
        }

        @Test
        void statAllowed_gameDenied_returnsEmptyWindow() {
            PlanResourcesResult statPlan = mock(PlanResourcesResult.class);
            when(statPlan.isAlwaysAllowed()).thenReturn(true);

            PlanResourcesResult gamePlan = mock(PlanResourcesResult.class);
            when(gamePlan.isAlwaysAllowed()).thenReturn(false);
            when(gamePlan.isAlwaysDenied()).thenReturn(true);

            when(permissionService.planResources(any(PermissionPrincipal.class), eq("basketball-stats"), eq("read")))
                    .thenReturn(statPlan);
            when(permissionService.planResources(any(PermissionPrincipal.class), eq("game"), eq("read")))
                    .thenReturn(gamePlan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

            Window<BasketballStats> result =
                    service.getStats(Set.of(1L), Set.of(), scrollable, TestConstants.principal(1L), blockedUserContext);

            assertTrue(result.getContent().isEmpty());
            verify(basketballStatsRepository, never()).findBy(any(Specification.class), any());
        }
    }

    @Nested
    class SaveStats {

        @Test
        void participant_canSaveStats_openMode_notFinalized() {
            Game game = createGame(1L, StatEntryMode.OPEN, false);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L, 98L));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, user);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballStats result = service.saveStats(request, TestConstants.principal(2L), null);

            assertNotNull(result);
            verify(basketballStatsRepository).save(any(BasketballStats.class));
        }

        @Test
        void organizer_canSaveStats() {
            Game game = createGame(1L, StatEntryMode.OPEN, false);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, user);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballStats result = service.saveStats(request, TestConstants.principal(1L), null);

            assertNotNull(result);
            verify(basketballStatsRepository).save(any(BasketballStats.class));
        }

        @Test
        void unrelatedUser_cannotSaveStats() {
            Game game = createGame(1L, StatEntryMode.OPEN, false);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            assertThrows(
                    AccessDeniedException.class, () -> service.saveStats(request, TestConstants.principal(99L), null));

            verify(basketballStatsRepository, never()).save(any());
        }

        @Test
        void participant_canSaveOwnStats_selfReportMode_notFinalized() {
            Game game = createGame(1L, StatEntryMode.SELF_REPORT, false);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, user);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballStats result = service.saveStats(request, TestConstants.principal(2L), null);

            assertNotNull(result);
        }

        @Test
        void participant_cannotSaveAnotherUsersStats_selfReportMode() {
            Game game = createGame(1L, StatEntryMode.SELF_REPORT, false);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L, 3L));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            assertThrows(
                    AccessDeniedException.class, () -> service.saveStats(request, TestConstants.principal(3L), null));

            verify(basketballStatsRepository, never()).save(any());
        }

        @Test
        void organizer_canSaveAnyStats_selfReportMode() {
            Game game = createGame(1L, StatEntryMode.SELF_REPORT, false);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, user);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballStats result = service.saveStats(request, TestConstants.principal(1L), null);

            assertNotNull(result);
        }

        @Test
        void participant_cannotSaveStats_whenFinalized() {
            Game game = createGame(1L, StatEntryMode.OPEN, true);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            assertThrows(
                    AccessDeniedException.class, () -> service.saveStats(request, TestConstants.principal(2L), null));

            verify(basketballStatsRepository, never()).save(any());
        }

        @Test
        void organizer_canSaveStats_whenFinalized() {
            Game game = createGame(1L, StatEntryMode.OPEN, true);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, user);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballStats result = service.saveStats(request, TestConstants.principal(1L), null);

            assertNotNull(result);
        }

        @Test
        void authorizationCheck_passesStatisticEnricherAttributes() {
            Game game = createGame(1L, StatEntryMode.OPEN, false);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L));

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.CREATE, true));
            mockSave(game, user);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            service.saveStats(request, TestConstants.principal(2L), null);

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_owner_id"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_editor_ids"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_participant_ids"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_status"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("stat_entry_mode"));
            assertThat(attrs.containsKey("game_result_reported")).isTrue();
        }

        @Test
        void saveBulk_tellsThePermissionCheckWhichGamesHaveAResult() {
            stubGames(Set.of(), List.of(), leagueGame(1L, 7L), leagueGame(2L, 8L));
            when(gameResultPresence.gameIdsWithResult(Set.of(1L, 2L))).thenReturn(Set.of(2L));
            stubPermissionAllowedForCreateAndUpdate();
            when(basketballStatsRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

            service.saveStatsBulk(
                    requestsInOrder(buildSaveRequest(10L, 1L), buildSaveRequest(10L, 2L)),
                    TestConstants.principal(1L),
                    null);

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            verify(permissionService, atLeastOnce()).hasPermission(any(PermissionPrincipal.class), captor.capture());
            assertThat(captor.getAllValues().stream()
                            .map(check -> check.getResource()
                                    .getAttributes()
                                    .get("game_result_reported")
                                    .getAttributeValue()
                                    .toValue()
                                    .getBoolValue())
                            .toList())
                    .containsExactly(false, true);
            verify(gameResultPresence, times(1)).gameIdsWithResult(any());
        }

        @Test
        void saveBulk_readsTheResultsAfterTheGamesAreLocked_andBeforeThePermissionCheck() {
            stubGames(Set.of(), List.of(), leagueGame(1L, 7L));
            stubPermissionAllowedForCreateAndUpdate();
            when(basketballStatsRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

            service.saveStatsBulk(requestsInOrder(buildSaveRequest(10L, 1L)), TestConstants.principal(1L), null);

            InOrder order = inOrder(gameWriteGate, gameResultPresence, permissionService);
            order.verify(gameWriteGate).shareLockGames(Set.of(1L));
            order.verify(gameResultPresence).gameIdsWithResult(Set.of(1L));
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
        }
    }

    @Nested
    class BulkRows {

        @BeforeEach
        void aGameWithEveryoneInIt() {
            stubGames(Set.of(), List.of(), leagueGame(1L, 7L));
            when(gameParticipantService.areUsersInGame(any(), eq(1L), any(PlaygroundPrincipal.class)))
                    .thenAnswer(inv -> {
                        Set<Long> userIds = inv.getArgument(0);
                        return userIds.stream().collect(Collectors.toMap(Function.identity(), _ -> true));
                    });
            when(playgroundUserRepository.getReferenceById(any())).thenAnswer(inv -> createUser(inv.getArgument(0)));
            stubPermissionAllowedForCreateAndUpdate();
            when(basketballStatsRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        }

        @Test
        void locksEveryRowAtOnce_afterTheGamesAndResults_beforeReadingTheRows() {
            save(List.of(buildSaveRequest(11L, 1L), buildSaveRequest(10L, 1L)));

            InOrder order = inOrder(gameWriteGate, gameResultPresence, advisoryLock, basketballStatsRepository);
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L));
            order.verify(gameWriteGate).shareLockGames(Set.of(1L));
            order.verify(gameResultPresence).gameIdsWithResult(Set.of(1L));
            order.verify(advisoryLock).lock(List.of("stats:basketball-stats:1:10", "stats:basketball-stats:1:11"));
            order.verify(basketballStatsRepository).findAll(any(Specification.class));
        }

        @Test
        void savesInTheSameOrder_whateverTheRequestOrder() {
            List<BasketballStats> forward =
                    save(List.of(buildSaveRequest(10L, 1L), buildSaveRequest(11L, 1L), buildSaveRequest(12L, 1L)));
            List<BasketballStats> reverse =
                    save(List.of(buildSaveRequest(12L, 1L), buildSaveRequest(11L, 1L), buildSaveRequest(10L, 1L)));

            assertThat(forward).extracting(stats -> stats.getUser().getId()).containsExactly(10L, 11L, 12L);
            assertThat(reverse).extracting(stats -> stats.getUser().getId()).containsExactly(10L, 11L, 12L);
        }

        @Test
        void twoHundredRows_areSaved() {
            assertThat(save(requestsForPlayers(200))).hasSize(200);
        }

        @Test
        void moreThanTwoHundredRows_areRefusedBeforeAnythingIsLockedOrRead() {
            assertThatThrownBy(() -> save(requestsForPlayers(201)))
                    .isInstanceOf(InvalidInputException.class)
                    .hasMessage("stats: TOO_MANY_ROWS");
            verifyNothingLockedOrRead();
        }

        @Test
        void noRows_areRefusedBeforeAnythingIsLockedOrRead() {
            assertThatThrownBy(() -> save(List.of()))
                    .isInstanceOf(InvalidInputException.class)
                    .hasMessage("stats: NO_ROWS");
            verifyNothingLockedOrRead();
        }

        @Test
        void aPlayerTwice_isRefusedBeforeAnythingIsLockedOrRead() {
            assertThatThrownBy(() -> save(List.of(assists(11L, 1L, 1), assists(10L, 1L, 2), assists(11L, 1L, 3))))
                    .isInstanceOf(InvalidInputException.class)
                    .hasMessage("stats[2].userId: DUPLICATE_PLAYER");
            verifyNothingLockedOrRead();
        }

        @Test
        void playersNotInTheGame_namesTheFirstOneInTheRequest() {
            when(gameParticipantService.areUsersInGame(any(), eq(1L), any(PlaygroundPrincipal.class)))
                    .thenReturn(Map.of(12L, true, 11L, false, 10L, false));

            assertThatThrownBy(() -> save(
                            List.of(buildSaveRequest(12L, 1L), buildSaveRequest(11L, 1L), buildSaveRequest(10L, 1L))))
                    .isInstanceOf(InvalidInputException.class)
                    .hasMessage("stats[1].userId: PLAYER_NOT_IN_GAME");
            verify(basketballStatsRepository, never()).saveAll(any());
        }

        private List<BasketballStats> save(List<BasketballStatsSaveRequest> requests) {
            return service.saveStatsBulk(requests, TestConstants.principal(1L), null);
        }

        private List<BasketballStatsSaveRequest> requestsForPlayers(int count) {
            return LongStream.rangeClosed(1, count)
                    .mapToObj(userId -> buildSaveRequest(userId, 1L))
                    .toList();
        }

        private void verifyNothingLockedOrRead() {
            verify(gameWriteGate, never()).lockParentsOf(anyCollection());
            verify(gameWriteGate, never()).shareLockGames(any());
            verifyNoInteractions(advisoryLock, gameResultPresence);
            verify(gameService, never()).getGames(any(), any(), any(), any());
            verify(basketballStatsRepository, never()).findAll(any(Specification.class));
        }
    }

    @Nested
    class ArchivedLeague {

        @Test
        void save_locksTheParentsBeforeTheGamesAreRead() {
            Game game = createGame(1L, StatEntryMode.OPEN, false);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(10L));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, user);

            service.saveStats(buildSaveRequest(10L, 1L), TestConstants.principal(1L), null);

            InOrder order = inOrder(gameWriteGate, gameService, basketballStatsRepository);
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L));
            order.verify(gameWriteGate).shareLockGames(Set.of(1L));
            order.verify(gameService).getGames(eq(Set.of(1L)), any(), any(), any());
            order.verify(basketballStatsRepository).save(any(BasketballStats.class));
        }

        @Test
        void saveBulk_locksTheParentsBeforeTheGamesAreRead() {
            stubGames(Set.of(), List.of(), leagueGame(1L, 7L), leagueGame(2L, 8L));
            stubPermissionAllowedForCreateAndUpdate();
            when(basketballStatsRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

            service.saveStatsBulk(
                    requestsInOrder(buildSaveRequest(10L, 1L), buildSaveRequest(10L, 2L)),
                    TestConstants.principal(1L),
                    null);

            InOrder order = inOrder(gameWriteGate, gameService, basketballStatsRepository);
            order.verify(gameWriteGate).lockParentsOf(Set.of(1L, 2L));
            order.verify(gameWriteGate).shareLockGames(Set.of(1L, 2L));
            order.verify(gameService).getGames(eq(Set.of(1L, 2L)), any(), any(), any());
            order.verify(basketballStatsRepository).saveAll(any());
        }

        @Test
        void saveBulk_readOnly_permitted_throwsGameReadOnly_noEntityCreatedOrChanged() {
            Game writable = leagueGame(1L, 8L);
            Game readOnly = leagueGame(2L, 7L);
            BasketballStats existing = createStats(100L, writable, createUser(10L));
            existing.setAssists(3);
            stubGames(Set.of(2L), List.of(existing), writable, readOnly);
            stubPermissionAllowedForCreateAndUpdate();

            assertReadOnly(
                    () -> service.saveStatsBulk(
                            requestsInOrder(assists(10L, 1L, 5), assists(10L, 2L, 5)),
                            TestConstants.principal(1L),
                            null),
                    2L);
            assertThat(existing.getAssists()).isEqualTo(3);
            verify(spiedService, never()).updateStatisticEntity(any(), any());
            verify(spiedService, never()).createNewStatisticEntity(any(), any(), any());
            verify(basketballStatsRepository, never()).saveAll(any());
        }

        @Test
        void save_readOnly_permitted_throwsGameReadOnly_nothingSaved() {
            stubGames(Set.of(1L), List.of(), leagueGame(1L, 7L));
            stubPermissionAllowedForCreateAndUpdate();

            assertReadOnly(() -> service.saveStats(buildSaveRequest(10L, 1L), TestConstants.principal(1L), null), 1L);
            verify(spiedService, never()).createNewStatisticEntity(any(), any(), any());
            verify(basketballStatsRepository, never()).save(any());
        }

        @Test
        void save_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            stubGames(Set.of(1L), List.of(), leagueGame(1L, 7L));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.saveStats(buildSaveRequest(10L, 1L), TestConstants.principal(3L), null));
            verify(basketballStatsRepository, never()).save(any());
        }

        @Test
        void save_readOnly_userNotInGame_inputCheckFirst() {
            stubGames(Set.of(1L), List.of(), leagueGame(1L, 7L));
            when(gameParticipantService.areUsersInGame(any(), eq(1L), any(PlaygroundPrincipal.class)))
                    .thenReturn(Map.of(10L, false));

            assertThatThrownBy(() -> service.saveStats(buildSaveRequest(10L, 1L), TestConstants.principal(1L), null))
                    .isInstanceOf(InvalidInputException.class)
                    .hasMessage("userId: PLAYER_NOT_IN_GAME");
            verify(permissionService, never())
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            verify(basketballStatsRepository, never()).save(any());
        }

        @Test
        void saveBulk_twoGames_namesTheLowestReadOnlyGame() {
            stubGames(Set.of(9L, 3L), List.of(), leagueGame(9L, 7L), leagueGame(3L, 7L));
            stubPermissionAllowedForCreateAndUpdate();

            assertReadOnly(
                    () -> service.saveStatsBulk(
                            requestsInOrder(buildSaveRequest(10L, 9L), buildSaveRequest(10L, 3L)),
                            TestConstants.principal(1L),
                            null),
                    3L);
            verify(spiedService, never()).createNewStatisticEntity(any(), any(), any());
            verify(basketballStatsRepository, never()).saveAll(any());
        }

        @Test
        void saveBulk_twoGames_namesTheLowestReadOnlyGame_lowestFirst() {
            stubGames(Set.of(9L, 3L), List.of(), leagueGame(9L, 7L), leagueGame(3L, 7L));
            stubPermissionAllowedForCreateAndUpdate();

            assertReadOnly(
                    () -> service.saveStatsBulk(
                            requestsInOrder(buildSaveRequest(10L, 3L), buildSaveRequest(10L, 9L)),
                            TestConstants.principal(1L),
                            null),
                    3L);
            verify(basketballStatsRepository, never()).saveAll(any());
        }

        @Test
        void save_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game = leagueGame(1L, 7L);
            stubGames(Set.of(), List.of(), game);
            when(gameWriteGate.lockParentsOf(Set.of(1L))).thenReturn(parentLock(Set.of()));

            assertThatThrownBy(() -> service.saveStats(buildSaveRequest(10L, 1L), TestConstants.principal(1L), null))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verify(permissionService, never())
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            verify(basketballStatsRepository, never()).save(any());
        }

        @Test
        void saveBulk_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game1 = leagueGame(1L, 7L);
            Game game2 = leagueGame(2L, 7L);
            stubGames(Set.of(), List.of(), game1, game2);
            when(gameWriteGate.lockParentsOf(Set.of(1L, 2L))).thenReturn(parentLock(Set.of(), game1));

            assertThatThrownBy(() -> service.saveStatsBulk(
                            requestsInOrder(buildSaveRequest(10L, 1L), buildSaveRequest(10L, 2L)),
                            TestConstants.principal(1L),
                            null))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verify(permissionService, never())
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            verify(basketballStatsRepository, never()).saveAll(any());
        }
    }

    @Nested
    class DeleteStats {

        @Test
        void organizer_canDeleteStats() {
            Game game = createGame(1L, StatEntryMode.OPEN, false);
            PlaygroundUser user = createUser(10L);
            BasketballStats stats = createStats(100L, game, user);
            Window<BasketballStats> firstWindow = Window.from(List.of(stats), i -> ScrollPosition.offset(), false);
            Window<BasketballStats> emptyWindow = Window.from(List.of(), i -> ScrollPosition.offset(), false);
            when(basketballStatsRepository.findBy(any(Specification.class), any()))
                    .thenReturn(firstWindow, emptyWindow);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of(2L));
            when(gameOwnershipResolver.resolve(1L)).thenReturn(new GameOwnershipResolver.GameOwnership(1L, List.of()));
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE, stats);

            List<BasketballStats> result = service.deleteStats(Set.of(1L), Set.of(10L), TestConstants.principal(1L));

            org.junit.jupiter.api.Assertions.assertEquals(1, result.size());
            verify(basketballStatsRepository).deleteAllByIdInBatch(List.of(100L));
        }

        @Test
        void participant_cannotDeleteStats() {
            Game game = createGame(1L, StatEntryMode.OPEN, false);
            PlaygroundUser user = createUser(10L);
            BasketballStats stats = createStats(100L, game, user);
            Window<BasketballStats> firstWindow = Window.from(List.of(stats), i -> ScrollPosition.offset(), false);
            when(basketballStatsRepository.findBy(any(Specification.class), any()))
                    .thenReturn(firstWindow);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of(2L));
            when(gameOwnershipResolver.resolve(1L)).thenReturn(new GameOwnershipResolver.GameOwnership(1L, List.of()));
            stubBatchPermissionDenied(PlaygroundResourceAction.DELETE, stats);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteStats(Set.of(1L), Set.of(10L), TestConstants.principal(2L)));

            verify(basketballStatsRepository, never()).deleteAllByIdInBatch(anyList());
        }

        @Test
        void emptyGameAndUserIds_returnsEmptyList() {
            List<BasketballStats> result = service.deleteStats(Set.of(), Set.of(), TestConstants.principal(1L));

            org.junit.jupiter.api.Assertions.assertTrue(result.isEmpty());
            verify(basketballStatsRepository, never()).findBy(any(Specification.class), any());
        }
    }

    private void setupGameAndUserMocks(Game game, PlaygroundUser user, Set<Long> participantUserIds) {
        Window<Game> gameWindow = Window.from(List.of(game), i -> ScrollPosition.offset(), false);
        when(gameService.getGames(
                        eq(Set.of(game.getId())), any(Scrollable.class), any(PlaygroundPrincipal.class), any()))
                .thenReturn(gameWindow);
        when(gameParticipantService.areUsersInGame(any(), eq(game.getId()), any(PlaygroundPrincipal.class)))
                .thenReturn(Map.of(user.getId(), true));
        when(gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId()))
                .thenReturn(participantUserIds);
        when(gameOwnershipResolver.resolve(game.getId()))
                .thenReturn(new GameOwnershipResolver.GameOwnership(1L, List.of()));
        when(playgroundUserRepository.getReferenceById(user.getId())).thenReturn(user);
        when(basketballStatsRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class)))
                .thenReturn(List.of());
    }

    private void stubGames(Set<Long> readOnlyGameIds, List<BasketballStats> existing, Game... games) {
        Set<Long> gameIds = Arrays.stream(games).map(Game::getId).collect(Collectors.toSet());
        when(gameWriteGate.lockParentsOf(gameIds)).thenReturn(parentLock(readOnlyGameIds, games));
        when(gameService.getGames(eq(gameIds), any(Scrollable.class), any(PlaygroundPrincipal.class), any()))
                .thenReturn(Window.from(List.of(games), i -> ScrollPosition.offset(), false));
        for (Game game : games) {
            when(gameParticipantService.areUsersInGame(any(), eq(game.getId()), any(PlaygroundPrincipal.class)))
                    .thenReturn(Map.of(10L, true));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId()))
                    .thenReturn(Set.of(10L));
            when(gameOwnershipResolver.resolve(game.getId()))
                    .thenReturn(new GameOwnershipResolver.GameOwnership(1L, List.of()));
        }
        when(playgroundUserRepository.getReferenceById(10L)).thenReturn(createUser(10L));
        when(basketballStatsRepository.findAll(any(Specification.class))).thenReturn(existing);
    }

    private Game leagueGame(Long id, Long leagueId) {
        Game game = createGame(id, StatEntryMode.OPEN, false);
        game.setLeagueId(leagueId);
        return game;
    }

    private static Set<BasketballStatsSaveRequest> requestsInOrder(BasketballStatsSaveRequest... requests) {
        return new LinkedHashSet<>(List.of(requests));
    }

    private static BasketballStatsSaveRequest assists(Long userId, Long gameId, int assists) {
        return BasketballStatsSaveRequest.builder()
                .userId(userId)
                .gameId(gameId)
                .assists(ArgumentValue.ofNullable(assists))
                .build();
    }

    private static void assertReadOnly(ThrowingCallable call, Long gameId) {
        assertThatThrownBy(call)
                .isInstanceOf(GameReadOnlyException.class)
                .extracting(e -> ((GameReadOnlyException) e).getGameId())
                .isEqualTo(gameId);
    }

    private void stubPermissionAllowedForCreateAndUpdate() {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(PlaygroundResourceAction.CREATE, true, PlaygroundResourceAction.UPDATE, true));
    }

    private void mockSave(Game game, PlaygroundUser user) {
        when(basketballStatsRepository.save(any(BasketballStats.class))).thenAnswer(inv -> {
            BasketballStats bs = inv.getArgument(0);
            if (bs.getId() == null) {
                bs.setId(999L);
                bs.setGame(game);
                bs.setUser(user);
            }
            return bs;
        });
    }

    private BasketballStatsSaveRequest buildSaveRequest(Long userId, Long gameId) {
        return BasketballStatsSaveRequest.builder()
                .userId(userId)
                .gameId(gameId)
                .build();
    }

    private void stubPermissionAllowed(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(action, true));
    }

    private void stubPermissionDenied(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(action, false));
    }

    private void stubBatchPermissionAllowed(PlaygroundResourceAction action, BasketballStats stats) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(invocation -> {
                    List<PermissionActionsOnResource> checks = invocation.getArgument(1);
                    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> result = new HashMap<>();
                    for (PermissionActionsOnResource check : checks) {
                        result.put(check.getResource(), Map.of(action, true));
                    }
                    return result;
                });
    }

    private void stubBatchPermissionDenied(PlaygroundResourceAction action, BasketballStats stats) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(invocation -> {
                    List<PermissionActionsOnResource> checks = invocation.getArgument(1);
                    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> result = new HashMap<>();
                    for (PermissionActionsOnResource check : checks) {
                        result.put(check.getResource(), Map.of(action, false));
                    }
                    return result;
                });
    }

    private Game createGame(Long id, StatEntryMode statEntryMode, boolean resultsFinalized) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(resultsFinalized ? GameStatus.FINALIZED : GameStatus.IN_PROGRESS);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(statEntryMode);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        return game;
    }

    private PlaygroundUser createUser(Long id) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        return user;
    }

    private BasketballStats createStats(Long id, Game game, PlaygroundUser user) {
        BasketballStats stats = new BasketballStats();
        stats.setId(id);
        stats.setGame(game);
        stats.setUser(user);
        return stats;
    }
}
