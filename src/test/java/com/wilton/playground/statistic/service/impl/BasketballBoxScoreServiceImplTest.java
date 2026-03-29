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

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.repository.BasketballBoxScoreRepository;
import com.wilton.playground.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.statistic.service.dto.BasketballBoxScoreSaveRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.BlockedUserContext;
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

class BasketballBoxScoreServiceImplTest {

    private BasketballBoxScoreService service;

    @Mock
    private BasketballBoxScoreRepository basketballBoxScoreRepository;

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
        BasketballBoxScoreServiceImpl impl = new BasketballBoxScoreServiceImpl(
                basketballBoxScoreRepository,
                gameService,
                gameParticipantService,
                playerRepository,
                gameEventPublisher,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver);
        Field emField = BasketballBoxScoreServiceImpl.class.getDeclaredField("entityManager");
        emField.setAccessible(true);
        emField.set(impl, entityManager);
        service = impl;
    }

    @Nested
    class GetBoxScores {

        @Test
        void alwaysAllowed_returnsBoxScoresFromRepository() {

            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            BasketballBoxScore boxScore = createBoxScore(
                    100L, createGame(1L, "organizer1", StatEntryMode.OPEN, false), createPlayer(10L, "player-user-1"));
            Window<BasketballBoxScore> expectedWindow =
                    Window.from(List.of(boxScore), i -> ScrollPosition.offset(), false);
            when(basketballBoxScoreRepository.findBy(any(Specification.class), any()))
                    .thenReturn(expectedWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

            Window<BasketballBoxScore> result = service.getBoxScores(
                    Set.of(1L), Set.of(), scrollable, createPrincipal("user1"), blockedUserContext);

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

            Window<BasketballBoxScore> result = service.getBoxScores(
                    Set.of(1L), Set.of(), scrollable, createPrincipal("user1"), blockedUserContext);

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
                    () -> service.getBoxScores(
                            Set.of(1L), Set.of(), scrollable, createPrincipal("user1"), blockedUserContext));
        }

        @Test
        void emptyGameAndPlayerIds_returnsEmptyWindow() {
            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

            Window<BasketballBoxScore> result =
                    service.getBoxScores(Set.of(), Set.of(), scrollable, createPrincipal("user1"), null);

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

            when(permissionService.planResources(
                            any(PermissionPrincipal.class), eq("basketball-box-score"), eq("read")))
                    .thenReturn(statPlan);
            when(permissionService.planResources(any(PermissionPrincipal.class), eq("game"), eq("read")))
                    .thenReturn(gamePlan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

            Window<BasketballBoxScore> result = service.getBoxScores(
                    Set.of(1L), Set.of(), scrollable, createPrincipal("user1"), blockedUserContext);

            assertTrue(result.getContent().isEmpty());
            verify(basketballBoxScoreRepository, never()).findBy(any(Specification.class), any());
        }
    }

    @Nested
    class SaveBoxScore {

        @Test
        void participant_canSaveBoxScore_openMode_notFinalized() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1", "other-user"));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, player);

            BasketballBoxScoreSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballBoxScore result = service.saveBoxScore(request, createPrincipal("player-user-1"), null);

            assertNotNull(result);
            verify(basketballBoxScoreRepository).save(any(BasketballBoxScore.class));
        }

        @Test
        void organizer_canSaveBoxScore() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, player);

            BasketballBoxScoreSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballBoxScore result = service.saveBoxScore(request, createPrincipal("organizer1"), null);

            assertNotNull(result);
            verify(basketballBoxScoreRepository).save(any(BasketballBoxScore.class));
        }

        @Test
        void unrelatedUser_cannotSaveBoxScore() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            BasketballBoxScoreSaveRequest request = buildSaveRequest(10L, 1L);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.saveBoxScore(request, createPrincipal("unrelated-user"), null));

            verify(basketballBoxScoreRepository, never()).save(any());
        }

        @Test
        void participant_canSaveOwnBoxScore_selfReportMode_notFinalized() {
            Game game = createGame(1L, "organizer1", StatEntryMode.SELF_REPORT, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, player);

            BasketballBoxScoreSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballBoxScore result = service.saveBoxScore(request, createPrincipal("player-user-1"), null);

            assertNotNull(result);
        }

        @Test
        void participant_cannotSaveAnotherPlayersBoxScore_selfReportMode() {
            Game game = createGame(1L, "organizer1", StatEntryMode.SELF_REPORT, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1", "player-user-2"));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            BasketballBoxScoreSaveRequest request = buildSaveRequest(10L, 1L);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.saveBoxScore(request, createPrincipal("player-user-2"), null));

            verify(basketballBoxScoreRepository, never()).save(any());
        }

        @Test
        void organizer_canSaveAnyBoxScore_selfReportMode() {
            Game game = createGame(1L, "organizer1", StatEntryMode.SELF_REPORT, false);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, player);

            BasketballBoxScoreSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballBoxScore result = service.saveBoxScore(request, createPrincipal("organizer1"), null);

            assertNotNull(result);
        }

        @Test
        void participant_cannotSaveBoxScore_whenFinalized() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, true);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            BasketballBoxScoreSaveRequest request = buildSaveRequest(10L, 1L);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.saveBoxScore(request, createPrincipal("player-user-1"), null));

            verify(basketballBoxScoreRepository, never()).save(any());
        }

        @Test
        void organizer_canSaveBoxScore_whenFinalized() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, true);
            Player player = createPlayer(10L, "player-user-1");
            setupGameAndPlayerMocks(game, player, Set.of("player-user-1"));
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            mockSave(game, player);

            BasketballBoxScoreSaveRequest request = buildSaveRequest(10L, 1L);

            BasketballBoxScore result = service.saveBoxScore(request, createPrincipal("organizer1"), null);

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

            BasketballBoxScoreSaveRequest request = buildSaveRequest(10L, 1L);

            service.saveBoxScore(request, createPrincipal("player-user-1"), null);

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_owner_id"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_editor_ids"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_participant_ids"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("results_finalized"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("stat_entry_mode"));
        }
    }

    @Nested
    class DeleteBoxScores {

        @Test
        void organizer_canDeleteBoxScores() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, false);
            Player player = createPlayer(10L, "player-user-1");
            BasketballBoxScore boxScore = createBoxScore(100L, game, player);
            Window<BasketballBoxScore> firstWindow =
                    Window.from(List.of(boxScore), i -> ScrollPosition.offset(), false);
            Window<BasketballBoxScore> emptyWindow = Window.from(List.of(), i -> ScrollPosition.offset(), false);
            // Both gameIds and playerIds non-empty → findAllByGame_IdInAndPlayer_IdIn is used.
            // Return boxScore on first call, then empty so the delete loop terminates.
            when(basketballBoxScoreRepository.findAllByGame_IdInAndPlayer_IdIn(
                            eq(Set.of(1L)), eq(Set.of(10L)), any(), any(), any()))
                    .thenReturn(firstWindow, emptyWindow);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("player-user-1"));
            when(gameOwnershipResolver.resolve(1L))
                    .thenReturn(new GameOwnershipResolver.GameOwnership("organizer1", List.of()));
            stubBatchPermissionAllowed(PlaygroundResourceAction.DELETE, boxScore);

            List<BasketballBoxScore> result =
                    service.deleteBoxScores(Set.of(1L), Set.of(10L), createPrincipal("organizer1"));

            org.junit.jupiter.api.Assertions.assertEquals(1, result.size());
            verify(basketballBoxScoreRepository).deleteAllByIdInBatch(List.of(100L));
        }

        @Test
        void participant_cannotDeleteBoxScores() {
            Game game = createGame(1L, "organizer1", StatEntryMode.OPEN, false);
            Player player = createPlayer(10L, "player-user-1");
            BasketballBoxScore boxScore = createBoxScore(100L, game, player);
            Window<BasketballBoxScore> firstWindow =
                    Window.from(List.of(boxScore), i -> ScrollPosition.offset(), false);
            // Both gameIds and playerIds non-empty → findAllByGame_IdInAndPlayer_IdIn is used
            when(basketballBoxScoreRepository.findAllByGame_IdInAndPlayer_IdIn(
                            eq(Set.of(1L)), eq(Set.of(10L)), any(), any(), any()))
                    .thenReturn(firstWindow);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("player-user-1"));
            when(gameOwnershipResolver.resolve(1L))
                    .thenReturn(new GameOwnershipResolver.GameOwnership("organizer1", List.of()));
            stubBatchPermissionDenied(PlaygroundResourceAction.DELETE, boxScore);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.deleteBoxScores(Set.of(1L), Set.of(10L), createPrincipal("player-user-1")));

            verify(basketballBoxScoreRepository, never()).deleteAllByIdInBatch(anyList());
        }

        @Test
        void emptyGameAndPlayerIds_returnsEmptyList() {
            List<BasketballBoxScore> result =
                    service.deleteBoxScores(Set.of(), Set.of(), createPrincipal("organizer1"));

            org.junit.jupiter.api.Assertions.assertTrue(result.isEmpty());
            verify(basketballBoxScoreRepository, never()).findAllByGame_IdIn(any(), any(), any(), any());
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
        when(basketballBoxScoreRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class)))
                .thenReturn(List.of());
    }

    private void mockSave(Game game, Player player) {
        when(basketballBoxScoreRepository.save(any(BasketballBoxScore.class))).thenAnswer(inv -> {
            BasketballBoxScore bs = inv.getArgument(0);
            if (bs.getId() == null) {
                bs.setId(999L);
                bs.setGame(game);
                bs.setPlayer(player);
            }
            return bs;
        });
    }

    private BasketballBoxScoreSaveRequest buildSaveRequest(Long playerId, Long gameId) {
        return BasketballBoxScoreSaveRequest.builder()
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

    private void stubBatchPermissionAllowed(PlaygroundResourceAction action, BasketballBoxScore boxScore) {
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

    private void stubBatchPermissionDenied(PlaygroundResourceAction action, BasketballBoxScore boxScore) {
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
        game.setGameStatus(GameStatus.IN_PROGRESS);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(statEntryMode);
        game.setResultsFinalized(resultsFinalized);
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

    private BasketballBoxScore createBoxScore(Long id, Game game, Player player) {
        BasketballBoxScore boxScore = new BasketballBoxScore();
        boxScore.setId(id);
        boxScore.setGame(game);
        boxScore.setPlayer(player);
        return boxScore;
    }
}
