package com.wilton.playground.statistic.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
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
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.service.BasketballStatsService;
import com.wilton.playground.statistic.service.dto.BasketballStatsSaveRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.EntityManager;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class BasketballStatsServiceImplTest {

    private BasketballStatsService service;

    @Mock
    private BasketballStatsRepository basketballStatsRepository;

    @Mock
    private GameService gameService;

    @Mock
    private GameParticipantService gameParticipantService;

    @Mock
    private PlayerRepository playerRepository;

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

    @BeforeEach
    void setUp() throws Exception {
        MockitoAnnotations.openMocks(this);
        BasketballStatsServiceImpl impl = new BasketballStatsServiceImpl(
                basketballStatsRepository,
                gameService,
                gameParticipantService,
                playerRepository,
                gameEventPublisher,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver);
        Field emField = BasketballStatsServiceImpl.class.getDeclaredField("entityManager");
        emField.setAccessible(true);
        emField.set(impl, entityManager);
        service = impl;
    }

    @Nested
    class GetStats {

        @Test
        void alwaysAllowed_returnsStatsFromRepository() {

            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            BasketballStats stats = createStats(
                    100L, createGame(1L, "organizer1", StatEntryMode.OPEN, false), createPlayer(10L, "player-user-1"));
            Window<BasketballStats> expectedWindow = Window.from(List.of(stats), i -> ScrollPosition.offset(), false);
            when(basketballStatsRepository.findBy(any(Specification.class), any()))
                    .thenReturn(expectedWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

            Window<BasketballStats> result =
                    service.getStats(Set.of(1L), Set.of(), scrollable, createPrincipal("user1"), blockedUserContext);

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
                    service.getStats(Set.of(1L), Set.of(), scrollable, createPrincipal("user1"), blockedUserContext);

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
                            Set.of(1L), Set.of(), scrollable, createPrincipal("user1"), blockedUserContext));
        }

        @Test
        void emptyGameAndPlayerIds_returnsEmptyWindow() {
            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

            Window<BasketballStats> result =
                    service.getStats(Set.of(), Set.of(), scrollable, createPrincipal("user1"), null);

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
                    service.getStats(Set.of(1L), Set.of(), scrollable, createPrincipal("user1"), blockedUserContext);

            assertTrue(result.getContent().isEmpty());
            verify(basketballStatsRepository, never()).findBy(any(Specification.class), any());
        }
    }

    @Nested
    class SaveStats {

        @Test
        void participant_canSaveStats_openMode_notFinalized() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1", "other-user"));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, player);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballStats result = service.saveStats(request, createPrincipal("player-user-1"), null);

            assertNotNull(result);
            verify(basketballStatsRepository).save(any(BasketballStats.class));
        }

        @Test
        void organizer_canSaveStats() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, player);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballStats result = service.saveStats(request, createPrincipal("organizer1"), null);

            assertNotNull(result);
            verify(basketballStatsRepository).save(any(BasketballStats.class));
        }

        @Test
        void unrelatedUser_cannotSaveStats() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.saveStats(request, createPrincipal("unrelated-user"), null));

            verify(basketballStatsRepository, never()).save(any());
        }

        @Test
        void participant_canSaveOwnStats_selfReportMode_notFinalized() {
            Game game = createGame(1L, "organizer1", StatEntryMode.SELF_REPORT, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, player);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballStats result = service.saveStats(request, createPrincipal("player-user-1"), null);

            assertNotNull(result);
        }

        @Test
        void participant_cannotSaveAnotherPlayersStats_selfReportMode() {
            Game game = createGame(1L, "organizer1", StatEntryMode.SELF_REPORT, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1", "player-user-2"));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.saveStats(request, createPrincipal("player-user-2"), null));

            verify(basketballStatsRepository, never()).save(any());
        }

        @Test
        void organizer_canSaveAnyStats_selfReportMode() {
            Game game = createGame(1L, "organizer1", StatEntryMode.SELF_REPORT, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, player);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballStats result = service.saveStats(request, createPrincipal("organizer1"), null);

            assertNotNull(result);
        }

        @Test
        void participant_cannotSaveStats_whenFinalized() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, true);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.saveStats(request, createPrincipal("player-user-1"), null));

            verify(basketballStatsRepository, never()).save(any());
        }

        @Test
        void organizer_canSaveStats_whenFinalized() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, true);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, player);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballStats result = service.saveStats(request, createPrincipal("organizer1"), null);

            assertNotNull(result);
        }

        @Test
        void authorizationCheck_passesStatisticEnricherAttributes() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.CREATE, true));
            mockSave(game, player);

            BasketballStatsSaveRequest request = buildSaveRequest(10L, 1L);

            service.saveStats(request, createPrincipal("player-user-1"), null);

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_owner_id"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_editor_ids"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_participant_ids"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_status"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("stat_entry_mode"));
        }
    }

    @Nested
    class DeleteStats {

        @Test
        void organizer_canDeleteStats() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, false);
            Player player = createPlayer(10L, "player-user-1");
            BasketballStats stats = createStats(100L, game, player);
            Window<BasketballStats> firstWindow = Window.from(List.of(stats), i -> ScrollPosition.offset(), false);
            Window<BasketballStats> emptyWindow = Window.from(List.of(), i -> ScrollPosition.offset(), false);
            // Return stats on first call, then empty so the delete loop terminates.
            when(basketballStatsRepository.findBy(any(Specification.class), any()))
                    .thenReturn(firstWindow, emptyWindow);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("player-user-1"));
            when(gameOwnershipResolver.resolve(1L))
                    .thenReturn(new GameOwnershipResolver.GameOwnership("organizer1", List.of()));
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE, stats);

            List<BasketballStats> result = service.deleteStats(Set.of(1L), Set.of(10L), createPrincipal("organizer1"));

            org.junit.jupiter.api.Assertions.assertEquals(1, result.size());
            verify(basketballStatsRepository).deleteAllByIdInBatch(List.of(100L));
        }

        @Test
        void participant_cannotDeleteStats() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, false);
            Player player = createPlayer(10L, "player-user-1");
            BasketballStats stats = createStats(100L, game, player);
            Window<BasketballStats> firstWindow = Window.from(List.of(stats), i -> ScrollPosition.offset(), false);
            when(basketballStatsRepository.findBy(any(Specification.class), any()))
                    .thenReturn(firstWindow);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("player-user-1"));
            when(gameOwnershipResolver.resolve(1L))
                    .thenReturn(new GameOwnershipResolver.GameOwnership("organizer1", List.of()));
            stubBatchPermissionDenied(PlaygroundResourceAction.DELETE, stats);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteStats(Set.of(1L), Set.of(10L), createPrincipal("player-user-1")));

            verify(basketballStatsRepository, never()).deleteAllByIdInBatch(anyList());
        }

        @Test
        void emptyGameAndPlayerIds_returnsEmptyList() {
            List<BasketballStats> result = service.deleteStats(Set.of(), Set.of(), createPrincipal("organizer1"));

            org.junit.jupiter.api.Assertions.assertTrue(result.isEmpty());
            verify(basketballStatsRepository, never()).findBy(any(Specification.class), any());
        }
    }

    private void setupGameAndPlayerMocks(Game game, Player player, Set<String> participantUserIds) {
        Window<Game> gameWindow = Window.from(List.of(game), i -> ScrollPosition.offset(), false);
        when(gameService.getGames(
                        eq(Set.of(game.getId())), any(Scrollable.class), any(PlaygroundPrincipal.class), any()))
                .thenReturn(gameWindow);
        when(gameParticipantService.arePlayersInGame(any(), eq(game.getId()), any(PlaygroundPrincipal.class)))
                .thenReturn(Map.of(player.getId(), true));
        when(gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId()))
                .thenReturn(participantUserIds);
        when(gameOwnershipResolver.resolve(game.getId()))
                .thenReturn(new GameOwnershipResolver.GameOwnership(game.getCreatedBy(), List.of()));
        when(playerRepository.getReferenceById(player.getId())).thenReturn(player);
        when(playerRepository.findWithUserByIdIn(eq(Set.of(player.getId())), any(), any(), any()))
                .thenReturn(Window.from(List.of(player), p -> ScrollPosition.offset()));
        when(basketballStatsRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class)))
                .thenReturn(List.of());
    }

    private void mockSave(Game game, Player player) {
        when(basketballStatsRepository.save(any(BasketballStats.class))).thenAnswer(inv -> {
            BasketballStats bs = inv.getArgument(0);
            if (bs.getId() == null) {
                bs.setId(999L);
                bs.setGame(game);
                bs.setPlayer(player);
            }
            return bs;
        });
    }

    private BasketballStatsSaveRequest buildSaveRequest(Long playerId, Long gameId) {
        return BasketballStatsSaveRequest.builder()
                .playerId(playerId)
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

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-user")),
                Locale.US);
    }

    private Game createGame(Long id, String createdBy, StatEntryMode statEntryMode, boolean resultsFinalized) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(resultsFinalized ? GameStatus.FINALIZED : GameStatus.IN_PROGRESS);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(statEntryMode);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        game.setCreatedBy(createdBy);
        return game;
    }

    private Player createPlayer(Long id, String userId) {
        Player player = new Player();
        player.setId(id);
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        player.setPlaygroundUser(user);
        return player;
    }

    private BasketballStats createStats(Long id, Game game, Player player) {
        BasketballStats stats = new BasketballStats();
        stats.setId(id);
        stats.setGame(game);
        stats.setPlayer(player);
        return stats;
    }
}
