package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.parentLock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.LocationService;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.UserPreferencesService;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.AccessDeniedException;

class GameServiceImplTest {
    private GameService gameService;

    @Mock
    private EntityManager entityManager;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private LocationService locationService;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private BlockedUserContext blockedUserContext;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameMemberRepository gameMemberRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private GameParticipantUserIdResolver gameParticipantUserIdResolver;

    @Mock
    private GameInviteeResolver gameInviteeResolver;

    @Mock
    private PlanResourcesResult plan;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private UserPreferencesService userPreferencesService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(gameWriteGate.lockParentsOf(anyCollection()))
                .thenAnswer(inv -> GameParentLocks.writable(inv.getArgument(0)));
        gameService = new GameServiceImpl(
                entityManager,
                gameRepository,
                permissionService,
                locationService,
                gameMetadataService,
                gameOwnershipResolver,
                gameMemberRepository,
                playgroundUserRepository,
                gameParticipantUserIdResolver,
                gameInviteeResolver,
                new GamePermissionPrincipals(userId -> new GroupAccess(Set.of(), Set.of()), userId -> Set.of()),
                gameWriteGate,
                userPreferencesService);

        // Default stub: resolveParticipantUserIds returns empty set for any game
        when(gameParticipantUserIdResolver.resolveParticipantUserIds(any())).thenReturn(Set.of());
        // Default stub: invitee resolver returns empty lists for any game
        when(gameInviteeResolver.resolve(any())).thenReturn(new GameInviteeResolver.GameInvitees(List.of(), List.of()));
    }

    @Nested
    class GetGames {

        @Test
        void alwaysDenied_returnsEmptyWindow() {
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();

            Window<GameSearchResult> result =
                    gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            assertTrue(result.getContent().isEmpty());
        }

        @Test
        void blockedUserContext_isCalledWithPrincipalId() {
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();

            gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            verify(blockedUserContext, atLeastOnce()).getBlockedUserIds();
        }

        @Test
        void viewerUserId_isSetWhenMyGamesIsTrue() {
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();
            request.setMyGames(true);

            gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            assertEquals(1L, request.getViewerUserId());
        }

        @Test
        void viewerUserId_isSetForAnyPrincipal_withoutFlags() {
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());
            QueryGameRequest request = new QueryGameRequest();

            gameService.getGames(
                    request,
                    List.of(),
                    ScrollSubrange.create(null, 10, true),
                    TestConstants.principal(1L),
                    blockedUserContext);

            assertThat(request.getViewerUserId()).isEqualTo(1L);
        }

        @Test
        void viewerUserId_isNotSetForNullPrincipal() {
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();
            request.setMyGames(true);

            gameService.getGames(request, List.of(), subrange, null, blockedUserContext);

            assertNull(request.getViewerUserId());
        }

        @Test
        void userIdFilter_hidden_returnsEmpty_withoutPlanningOrQuerying() {
            when(userPreferencesService.filterGameHistoryVisible(Set.of(7L), TestConstants.principal(1L)))
                    .thenReturn(Set.of());
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();
            request.setUserId(7L);

            Window<GameSearchResult> result =
                    gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            assertThat(result.getContent()).isEmpty();
            assertThat(result.hasNext()).isFalse();
            verifyNoInteractions(permissionService, entityManager);
        }

        @Test
        void userIdFilter_visible_proceedsToThePlan() {
            when(userPreferencesService.filterGameHistoryVisible(Set.of(7L), TestConstants.principal(1L)))
                    .thenReturn(Set.of(7L));
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();
            request.setUserId(7L);

            gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            verify(permissionService).planResources(any(PermissionPrincipal.class), any(), any());
        }

        @Test
        void userIdFilter_anonymous_passesTheNullPrincipal() {
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            QueryGameRequest request = new QueryGameRequest();
            request.setUserId(7L);

            gameService.getGames(request, List.of(), ScrollSubrange.create(null, 10, true), null, null);

            verify(userPreferencesService).filterGameHistoryVisible(Set.of(7L), null);
        }

        @Test
        void noUserIdFilter_neverReadsPreferences() {
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            ScrollSubrange subrange = ScrollSubrange.create(null, 10, true);
            QueryGameRequest request = new QueryGameRequest();
            request.setMyGames(true);

            gameService.getGames(request, List.of(), subrange, TestConstants.principal(1L), blockedUserContext);

            verifyNoInteractions(userPreferencesService);
        }
    }

    @Nested
    class CreateGame {

        @Test
        void setsVisibilityAndStatEntryMode() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            request.setVisibility(GameVisibility.PROTECTED);
            request.setStatEntryMode(StatEntryMode.SELF_REPORT);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> {
                Game g = inv.getArgument(0);
                g.setId(1L);
                return g;
            });
            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);

            Game result = gameService.createGame(request, TestConstants.principal(1L));

            assertEquals(GameVisibility.PROTECTED, result.getVisibility());
            assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
            ArgumentCaptor<GameMember> memberCaptor = ArgumentCaptor.forClass(GameMember.class);
            verify(gameMemberRepository).save(memberCaptor.capture());
            GameMember savedMember = memberCaptor.getValue();
            assertEquals(GameRole.OWNER, savedMember.getRole());
            assertEquals(userRef, savedMember.getUser());
        }

        @Test
        void savesLocation() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            Location location = new Location();
            request.setLocation(location);
            Location savedLocation = new Location();
            savedLocation.setId(10L);
            when(locationService.saveLocation(location)).thenReturn(savedLocation);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> {
                Game g = inv.getArgument(0);
                g.setId(1L);
                return g;
            });
            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);

            Game result = gameService.createGame(request, TestConstants.principal(1L));

            assertEquals(savedLocation, result.getLocation());
            verify(locationService).saveLocation(location);
            ArgumentCaptor<GameMember> memberCaptor = ArgumentCaptor.forClass(GameMember.class);
            verify(gameMemberRepository).save(memberCaptor.capture());
            GameMember savedMember = memberCaptor.getValue();
            assertEquals(GameRole.OWNER, savedMember.getRole());
            assertEquals(userRef, savedMember.getUser());
        }

        @Test
        void noLocation_skipsLocationService() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            request.setLocation(null);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> {
                Game g = inv.getArgument(0);
                g.setId(1L);
                return g;
            });
            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);

            gameService.createGame(request, TestConstants.principal(1L));

            verify(locationService, never()).saveLocation(any());
            ArgumentCaptor<GameMember> memberCaptor = ArgumentCaptor.forClass(GameMember.class);
            verify(gameMemberRepository).save(memberCaptor.capture());
            GameMember savedMember = memberCaptor.getValue();
            assertEquals(GameRole.OWNER, savedMember.getRole());
            assertEquals(userRef, savedMember.getUser());
        }

        @Test
        void denied_throwsAccessDeniedException() {
            stubPermissionDenied(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();

            assertThrows(
                    AccessDeniedException.class, () -> gameService.createGame(request, TestConstants.principal(1L)));
        }

        @Test
        void copiesEndDate() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            request.setEndDate(Instant.parse("2025-06-01T13:30:00Z"));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(new PlaygroundUser());

            Game result = gameService.createGame(request, TestConstants.principal(1L));

            assertEquals(Instant.parse("2025-06-01T13:30:00Z"), result.getEndDate());
        }

        @Test
        void endDateBeforeStartDate_throwsAndSkipsSave() {
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            CreateGameRequest request = createGameRequest();
            request.setEndDate(Instant.parse("2025-06-01T11:00:00Z"));

            assertThrows(
                    IllegalStateException.class, () -> gameService.createGame(request, TestConstants.principal(1L)));
            verify(gameRepository, never()).save(any());
        }
    }

    @Nested
    class IsReadable {

        @Test
        void denied_returnsFalseWithoutThrowing() {
            Game game = createGame(1L, 1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.READ);

            assertThat(gameService.isReadable(game, TestConstants.principal(3L)))
                    .isFalse();
        }

        @Test
        void nullPrincipal_checksAsAnonymous() {
            Game game = createGame(1L, 1L);
            stubOwnershipResolve(1L, 1L);
            ArgumentCaptor<PermissionPrincipal> captor = ArgumentCaptor.forClass(PermissionPrincipal.class);
            when(permissionService.hasPermission(captor.capture(), any(PermissionActionsOnResource.class)))
                    .thenReturn(Map.of(PlaygroundResourceAction.READ, true));

            assertThat(gameService.isReadable(game, null)).isTrue();
            assertThat(captor.getValue().getRoles()).containsExactly("anonymous");
        }
    }

    @Nested
    class UpdateGame {

        @BeforeEach
        void lockedLoadSeesTheSameGameAsFindById() {
            // In production the locked row is the managed instance findById then returns.
            when(gameRepository.findWithLockById(any())).thenAnswer(inv -> gameRepository.findById(inv.getArgument(0)));
        }

        @Test
        void updateGame_locksBeforeReadCheck() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L));

            InOrder order = inOrder(gameRepository, permissionService);
            order.verify(gameRepository).findWithLockById(1L);
            // Exactly the READ check and the UPDATE check run after the lock. Had the lock moved after
            // getGameStrict, the READ check would precede it and only one check would follow it.
            order.verify(permissionService, times(2)).hasPermission(any(), any(PermissionActionsOnResource.class));
        }

        @Test
        void updatesVisibility() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = new UpdateGameRequest();
            request.setId(1L);
            request.setStartDate(ArgumentValue.omitted());
            request.setEndDate(ArgumentValue.omitted());
            request.setLocation(ArgumentValue.omitted());
            request.setMetadata(ArgumentValue.omitted());
            request.setVisibility(ArgumentValue.ofNullable(GameVisibility.PROTECTED));
            request.setStatEntryMode(ArgumentValue.omitted());

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertEquals(GameVisibility.PROTECTED, result.getVisibility());
        }

        @Test
        void updatesStatEntryMode() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = new UpdateGameRequest();
            request.setId(1L);
            request.setStartDate(ArgumentValue.omitted());
            request.setEndDate(ArgumentValue.omitted());
            request.setLocation(ArgumentValue.omitted());
            request.setMetadata(ArgumentValue.omitted());
            request.setVisibility(ArgumentValue.omitted());
            request.setStatEntryMode(ArgumentValue.ofNullable(StatEntryMode.SELF_REPORT));

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
        }

        @Test
        void authorizationCheck_passesGameOwnershipEnricher() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenAnswer(invocation -> {
                        PermissionActionsOnResource check = invocation.getArgument(1);
                        PlaygroundResourceAction requested =
                                check.getResourceActions().iterator().next();
                        return Map.of(requested, true);
                    });
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = createOmittedUpdateRequest(1L);

            gameService.updateGame(request, TestConstants.principal(1L));

            // captor.getValue() returns the last captured call (the UPDATE check)
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_owner_id"));
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_editor_ids"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateGameRequest request = createOmittedUpdateRequest(1L);

            assertThrows(
                    AccessDeniedException.class, () -> gameService.updateGame(request, TestConstants.principal(1L)));
        }

        @Test
        void notFound_throwsResourceNotFound() {
            // doReturn: when(...) would invoke the delegating stub and record a findById call.
            doReturn(Optional.empty()).when(gameRepository).findWithLockById(999L);

            UpdateGameRequest request = createOmittedUpdateRequest(999L);

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> gameService.updateGame(request, TestConstants.principal(1L)));
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void startDateAfterEndDate_throwsIllegalState() {
            Game game = createGame(1L, 1L);
            game.setEndDate(Instant.parse("2025-01-01T00:00:00Z"));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            UpdateGameRequest request = new UpdateGameRequest();
            request.setId(1L);
            request.setStartDate(ArgumentValue.ofNullable(Instant.parse("2025-06-01T00:00:00Z")));
            request.setEndDate(ArgumentValue.omitted());
            request.setLocation(ArgumentValue.omitted());
            request.setMetadata(ArgumentValue.omitted());
            request.setVisibility(ArgumentValue.omitted());
            request.setStatEntryMode(ArgumentValue.omitted());

            assertThrows(
                    IllegalStateException.class, () -> gameService.updateGame(request, TestConstants.principal(1L)));
        }

        @Test
        void endDateBeforeStartDate_throwsIllegalState() {
            Game game = createGame(1L, 1L);
            game.setStartDate(Instant.parse("2025-06-01T00:00:00Z"));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            UpdateGameRequest request = new UpdateGameRequest();
            request.setId(1L);
            request.setStartDate(ArgumentValue.omitted());
            request.setEndDate(ArgumentValue.ofNullable(Instant.parse("2025-01-01T00:00:00Z")));
            request.setLocation(ArgumentValue.omitted());
            request.setMetadata(ArgumentValue.omitted());
            request.setVisibility(ArgumentValue.omitted());
            request.setStatEntryMode(ArgumentValue.omitted());

            assertThrows(
                    IllegalStateException.class, () -> gameService.updateGame(request, TestConstants.principal(1L)));
        }

        @Test
        void visibilityOmitted_doesNotChangeVisibility() {
            Game game = createGame(1L, 1L);
            game.setVisibility(GameVisibility.PUBLIC);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = createOmittedUpdateRequest(1L);

            Game result = gameService.updateGame(request, TestConstants.principal(1L));

            assertEquals(GameVisibility.PUBLIC, result.getVisibility());
        }

        @Test
        void update_locksTheParentBeforeTheGame() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
        }

        /** A start after the end would be InvalidDateRangeError; read-only answers first. */
        @Test
        void update_readOnly_invalidDates_throwsGameReadOnly_notInvalidDateRange() {
            Game game = readOnlyLeagueGame(1L);
            game.setEndDate(Instant.parse("2025-01-01T00:00:00Z"));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            UpdateGameRequest request = createOmittedUpdateRequest(1L);
            request.setStartDate(ArgumentValue.ofNullable(Instant.parse("2025-06-02T00:00:00Z")));

            assertReadOnly(() -> gameService.updateGame(request, TestConstants.principal(1L)));
            verify(gameRepository, never()).save(any());
        }

        @Test
        void update_readOnly_emptyInput_throwsGameReadOnly_notNoOp() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertReadOnly(() -> gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L)));
            verify(gameRepository, never()).save(any());
        }

        @Test
        void update_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(3L)));
            verify(gameRepository, never()).save(any());
        }

        @Test
        void update_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game = createGame(1L, 1L);
            when(gameWriteGate.lockParentsOf(List.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertThatThrownBy(
                            () -> gameService.updateGame(createOmittedUpdateRequest(1L), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService);
            verify(gameRepository, never()).save(any());
        }
    }

    @Nested
    class DeleteGame {

        @BeforeEach
        void lockedLoadSeesTheSameGameAsFindById() {
            // In production the locked row is the managed instance findById then returns.
            when(gameRepository.findWithLockById(any())).thenAnswer(inv -> gameRepository.findById(inv.getArgument(0)));
        }

        @Test
        void deleteGame_locksBeforeReadCheckAndDelete() {
            Game game = createGame(1L, 1L);
            doReturn(Optional.of(game)).when(gameRepository).findWithLockById(1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            gameService.deleteGame(1L, TestConstants.principal(1L));

            // The game row lock comes before the load, both permission checks and the cascading delete, so
            // the child rows are deleted only while the game row is already held.
            InOrder order = inOrder(gameRepository, permissionService);
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(gameRepository).findById(1L);
            order.verify(permissionService, times(2)).hasPermission(any(), any(PermissionActionsOnResource.class));
            order.verify(gameRepository).deleteById(1L);
        }

        @Test
        void deletesGame() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            Optional<Game> result = gameService.deleteGame(1L, TestConstants.principal(1L));

            assertTrue(result.isPresent());
            verify(gameRepository).deleteById(1L);
        }

        @Test
        void authorizationCheck_passesGameOwnershipEnricher() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenAnswer(invocation -> {
                        PermissionActionsOnResource check = invocation.getArgument(1);
                        PlaygroundResourceAction requested =
                                check.getResourceActions().iterator().next();
                        return Map.of(requested, true);
                    });

            gameService.deleteGame(1L, TestConstants.principal(1L));

            // captor.getValue() returns the last captured call (the DELETE check)
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_owner_id"));
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_editor_ids"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(AccessDeniedException.class, () -> gameService.deleteGame(1L, TestConstants.principal(1L)));
        }

        @Test
        void notFound_returnsEmptyOptional() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            Optional<Game> result = gameService.deleteGame(999L, TestConstants.principal(1L));

            assertTrue(result.isEmpty());
            verify(gameRepository).findWithLockById(999L);
            verify(gameRepository, never()).deleteById(any());
        }

        @Test
        void delete_locksTheParentBeforeTheGame() {
            Game game = createGame(1L, 1L);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            gameService.deleteGame(1L, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(gameRepository).deleteById(1L);
        }

        @Test
        void delete_readOnly_owner_throwsGameReadOnly_nothingDeleted() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            assertReadOnly(() -> gameService.deleteGame(1L, TestConstants.principal(1L)));
            verify(gameRepository, never()).deleteById(any());
        }

        /** Guard: the pre-read finds no game, so the lock is empty, and a missing game is still not found. */
        @Test
        void delete_missingGame_returnsEmpty() {
            when(gameWriteGate.lockParentsOf(List.of(999L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            Optional<Game> result = gameService.deleteGame(999L, TestConstants.principal(1L));

            assertThat(result).isEmpty();
            verifyNoInteractions(permissionService);
            verify(gameRepository, never()).deleteById(any());
        }

        @Test
        void delete_readOnly_notTheOwner_throwsAccessDenied_notReadOnly() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(AccessDeniedException.class, () -> gameService.deleteGame(1L, TestConstants.principal(3L)));
            verify(gameRepository, never()).deleteById(any());
        }

        @Test
        void delete_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game = createGame(1L, 1L);
            when(gameWriteGate.lockParentsOf(List.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            assertThatThrownBy(() -> gameService.deleteGame(1L, TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService);
            verify(gameRepository, never()).deleteById(any());
        }
    }

    private Game createGame(Long id, Long createdBy) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        game.setCreatedBy(createdBy);
        return game;
    }

    /** A game of league 7, found by findById (and so by the locked load), whose parent lock reports it read-only. */
    private Game readOnlyLeagueGame(Long id) {
        Game game = createGame(id, 1L);
        game.setLeagueId(7L);
        when(gameRepository.findById(id)).thenReturn(Optional.of(game));
        when(gameWriteGate.lockParentsOf(List.of(id))).thenReturn(parentLock(Set.of(id), game));
        return game;
    }

    private static void assertReadOnly(ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOf(GameReadOnlyException.class)
                .extracting(e -> ((GameReadOnlyException) e).getGameId())
                .isEqualTo(1L);
    }

    private CreateGameRequest createGameRequest() {
        CreateGameRequest request = new CreateGameRequest();
        request.setSportType(SportType.BASKETBALL);
        request.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        request.setMetadata(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
        request.setVisibility(GameVisibility.PUBLIC);
        request.setStatEntryMode(StatEntryMode.OPEN);
        return request;
    }

    private UpdateGameRequest createOmittedUpdateRequest(Long id) {
        UpdateGameRequest request = new UpdateGameRequest();
        request.setId(id);
        request.setStartDate(ArgumentValue.omitted());
        request.setEndDate(ArgumentValue.omitted());
        request.setLocation(ArgumentValue.omitted());
        request.setMetadata(ArgumentValue.omitted());
        request.setVisibility(ArgumentValue.omitted());
        request.setStatEntryMode(ArgumentValue.omitted());
        return request;
    }

    private void stubOwnershipResolve(Long gameId, Long ownerId) {
        when(gameOwnershipResolver.resolve(gameId))
                .thenReturn(new GameOwnershipResolver.GameOwnership(ownerId, List.of()));
    }

    private void stubPermissionAllowed(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenAnswer(invocation -> {
                    PermissionActionsOnResource check = invocation.getArgument(1);
                    PlaygroundResourceAction requested =
                            check.getResourceActions().iterator().next();
                    return Map.of(requested, true);
                });
    }

    private void stubPermissionDenied(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenAnswer(invocation -> {
                    PermissionActionsOnResource check = invocation.getArgument(1);
                    PlaygroundResourceAction requested =
                            check.getResourceActions().iterator().next();
                    // Deny only the target action; allow READ (for getGameStrict internal check)
                    if (requested == action) {
                        return Map.of(requested, false);
                    }
                    return Map.of(requested, true);
                });
    }
}
