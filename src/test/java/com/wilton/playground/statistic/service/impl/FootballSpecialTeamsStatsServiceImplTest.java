package com.wilton.playground.statistic.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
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
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameResultPresence;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.repository.FootballSpecialTeamsStatsRepository;
import com.wilton.playground.statistic.service.FootballSpecialTeamsStatsService;
import com.wilton.playground.statistic.service.dto.FootballSpecialTeamsStatsSaveRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.EntityManager;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class FootballSpecialTeamsStatsServiceImplTest {

    private FootballSpecialTeamsStatsService service;

    @Mock
    private FootballSpecialTeamsStatsRepository repository;

    @Mock
    private GameService gameService;

    @Mock
    private GameParticipantService gameParticipantService;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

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
        FootballSpecialTeamsStatsServiceImpl impl = new FootballSpecialTeamsStatsServiceImpl(
                repository,
                gameService,
                gameParticipantService,
                playgroundUserRepository,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver,
                new GamePermissionPrincipals(userId -> new GroupAccess(Set.of(), Set.of()), userId -> Set.of()),
                gameWriteGate,
                gameResultPresence,
                advisoryLock);
        Field emField = FootballSpecialTeamsStatsServiceImpl.class.getDeclaredField("entityManager");
        emField.setAccessible(true);
        emField.set(impl, entityManager);
        service = impl;
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Nested
    class GetStats {

        @Test
        void alwaysAllowed_returnsStatsFromRepository() {
            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            FootballSpecialTeamsStats stats =
                    createStats(100L, createGame(1L, StatEntryMode.OPEN, false), createUser(10L));
            Window<FootballSpecialTeamsStats> expectedWindow =
                    Window.from(List.of(stats), i -> ScrollPosition.offset(), false);
            when(repository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

            Window<FootballSpecialTeamsStats> result =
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

            Window<FootballSpecialTeamsStats> result =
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

            Window<FootballSpecialTeamsStats> result =
                    service.getStats(Set.of(), Set.of(), scrollable, TestConstants.principal(1L), null);

            assertTrue(result.getContent().isEmpty());
            verify(permissionService, never()).planResources(any(), any(), any());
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

            FootballSpecialTeamsStatsSaveRequest request = buildSaveRequest(10L, 1L);

            FootballSpecialTeamsStats result = service.saveStats(request, TestConstants.principal(2L), null);

            assertNotNull(result);
            verify(repository).save(any(FootballSpecialTeamsStats.class));
        }

        @Test
        void organizer_canSaveStats() {
            Game game = createGame(1L, StatEntryMode.OPEN, false);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, user);

            FootballSpecialTeamsStatsSaveRequest request = buildSaveRequest(10L, 1L);

            FootballSpecialTeamsStats result = service.saveStats(request, TestConstants.principal(1L), null);

            assertNotNull(result);
            verify(repository).save(any(FootballSpecialTeamsStats.class));
        }

        @Test
        void unrelatedUser_cannotSaveStats() {
            Game game = createGame(1L, StatEntryMode.OPEN, false);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            FootballSpecialTeamsStatsSaveRequest request = buildSaveRequest(10L, 1L);

            assertThrows(
                    AccessDeniedException.class, () -> service.saveStats(request, TestConstants.principal(99L), null));

            verify(repository, never()).save(any());
        }

        @Test
        void participant_cannotSaveStats_whenFinalized() {
            Game game = createGame(1L, StatEntryMode.OPEN, true);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            FootballSpecialTeamsStatsSaveRequest request = buildSaveRequest(10L, 1L);

            assertThrows(
                    AccessDeniedException.class, () -> service.saveStats(request, TestConstants.principal(2L), null));

            verify(repository, never()).save(any());
        }

        @Test
        void organizer_canSaveStats_whenFinalized() {
            Game game = createGame(1L, StatEntryMode.OPEN, true);
            PlaygroundUser user = createUser(10L);
            setupGameAndUserMocks(game, user, Set.of(2L));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, user);

            FootballSpecialTeamsStatsSaveRequest request = buildSaveRequest(10L, 1L);

            FootballSpecialTeamsStats result = service.saveStats(request, TestConstants.principal(1L), null);

            assertNotNull(result);
        }
    }

    @Nested
    class DeleteStats {

        @Test
        void organizer_canDeleteStats() {
            Game game = createGame(1L, StatEntryMode.OPEN, false);
            PlaygroundUser user = createUser(10L);
            FootballSpecialTeamsStats stats = createStats(100L, game, user);
            Window<FootballSpecialTeamsStats> firstWindow =
                    Window.from(List.of(stats), i -> ScrollPosition.offset(), false);
            Window<FootballSpecialTeamsStats> emptyWindow = Window.from(List.of(), i -> ScrollPosition.offset(), false);
            when(repository.findBy(any(Specification.class), any())).thenReturn(firstWindow, emptyWindow);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of(2L));
            when(gameOwnershipResolver.resolve(1L)).thenReturn(new GameOwnershipResolver.GameOwnership(1L, List.of()));
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE);

            List<FootballSpecialTeamsStats> result =
                    service.deleteStats(Set.of(1L), Set.of(10L), TestConstants.principal(1L));

            assertEquals(1, result.size());
            verify(repository).deleteAllByIdInBatch(List.of(100L));
        }

        @Test
        void participant_cannotDeleteStats() {
            Game game = createGame(1L, StatEntryMode.OPEN, false);
            PlaygroundUser user = createUser(10L);
            FootballSpecialTeamsStats stats = createStats(100L, game, user);
            Window<FootballSpecialTeamsStats> firstWindow =
                    Window.from(List.of(stats), i -> ScrollPosition.offset(), false);
            when(repository.findBy(any(Specification.class), any())).thenReturn(firstWindow);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of(2L));
            when(gameOwnershipResolver.resolve(1L)).thenReturn(new GameOwnershipResolver.GameOwnership(1L, List.of()));
            stubBatchPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteStats(Set.of(1L), Set.of(10L), TestConstants.principal(2L)));

            verify(repository, never()).deleteAllByIdInBatch(anyList());
        }

        @Test
        void emptyGameAndUserIds_returnsEmptyList() {
            List<FootballSpecialTeamsStats> result =
                    service.deleteStats(Set.of(), Set.of(), TestConstants.principal(1L));

            assertTrue(result.isEmpty());
            verify(repository, never()).findBy(any(Specification.class), any());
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
        when(repository.findAll(any(org.springframework.data.jpa.domain.Specification.class)))
                .thenReturn(List.of());
    }

    private void mockSave(Game game, PlaygroundUser user) {
        when(repository.save(any(FootballSpecialTeamsStats.class))).thenAnswer(inv -> {
            FootballSpecialTeamsStats s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(999L);
                s.setGame(game);
                s.setUser(user);
            }
            return s;
        });
    }

    private FootballSpecialTeamsStatsSaveRequest buildSaveRequest(Long userId, Long gameId) {
        return FootballSpecialTeamsStatsSaveRequest.builder()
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

    private void stubBatchPermissionAllowed(PlaygroundResourceAction action) {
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

    private void stubBatchPermissionDenied(PlaygroundResourceAction action) {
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
        game.setSportType(SportType.FOOTBALL);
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

    private FootballSpecialTeamsStats createStats(Long id, Game game, PlaygroundUser user) {
        FootballSpecialTeamsStats stats = new FootballSpecialTeamsStats();
        stats.setId(id);
        stats.setGame(game);
        stats.setUser(user);
        return stats;
    }
}
