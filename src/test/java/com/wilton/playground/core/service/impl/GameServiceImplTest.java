package com.wilton.playground.core.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.LocationService;
import com.wilton.playground.core.domain.BasketballFormat;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import dev.cerbos.sdk.PlanResourcesResult;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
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
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class GameServiceImplTest {
    private GameService gameService;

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

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gameService = new GameServiceImpl(
                gameRepository,
                permissionService,
                locationService,
                gameMetadataService,
                gameOwnershipResolver,
                gameMemberRepository,
                playgroundUserRepository,
                gameParticipantUserIdResolver,
                gameInviteeResolver);

        // Default stub: resolveParticipantUserIds returns empty set for any game
        when(gameParticipantUserIdResolver.resolveParticipantUserIds(any())).thenReturn(Set.of());
        // Default stub: invitee resolvers return empty lists for any game
        when(gameInviteeResolver.resolvePendingInviteeUserIds(any())).thenReturn(List.of());
        when(gameInviteeResolver.resolveAcceptedInviteeUserIds(any())).thenReturn(List.of());
    }

    @Nested
    class GetGames {

        @Test
        void alwaysAllowed_returnsGamesFromRepository() {

            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Game game = createGame(1L, "organizer1");
            Window<Game> expectedWindow = Window.from(List.of(game), i -> ScrollPosition.offset(), false);
            when(gameRepository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "startDate"));
            QueryGameRequest request = new QueryGameRequest();

            Window<Game> result =
                    gameService.getGames(request, scrollable, createPrincipal("user1"), blockedUserContext);

            assertEquals(1, result.getContent().size());
            verify(gameRepository).findBy(any(Specification.class), any());
        }

        @Test
        void alwaysDenied_returnsEmptyWindow() {

            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "startDate"));
            QueryGameRequest request = new QueryGameRequest();

            Window<Game> result =
                    gameService.getGames(request, scrollable, createPrincipal("user1"), blockedUserContext);

            assertTrue(result.getContent().isEmpty());
            verify(gameRepository, never()).findBy(any(Specification.class), any());
        }

        @Test
        void blockedUserContext_isCalledWithPrincipalId() {

            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Window<Game> emptyWindow = Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
            when(gameRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "startDate"));
            QueryGameRequest request = new QueryGameRequest();

            gameService.getGames(request, scrollable, createPrincipal("user1"), blockedUserContext);

            verify(blockedUserContext).getBlockedUserIds();
        }

        @Test
        void pagination_passesScrollableToRepository() {

            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            Window<Game> emptyWindow = Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
            when(gameRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

            Scrollable scrollable =
                    new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "startDate"));
            QueryGameRequest request = new QueryGameRequest();

            gameService.getGames(request, scrollable, createPrincipal("user1"), blockedUserContext);

            verify(gameRepository).findBy(any(Specification.class), any());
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
            userRef.setId("user1");
            when(playgroundUserRepository.getReferenceById("user1")).thenReturn(userRef);

            Game result = gameService.createGame(request, createPrincipal("user1"));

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
            userRef.setId("user1");
            when(playgroundUserRepository.getReferenceById("user1")).thenReturn(userRef);

            Game result = gameService.createGame(request, createPrincipal("user1"));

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
            userRef.setId("user1");
            when(playgroundUserRepository.getReferenceById("user1")).thenReturn(userRef);

            gameService.createGame(request, createPrincipal("user1"));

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

            assertThrows(AccessDeniedException.class, () -> gameService.createGame(request, createPrincipal("user1")));
        }
    }

    @Nested
    class UpdateGame {

        @Test
        void updatesVisibility() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");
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

            Game result = gameService.updateGame(request, createPrincipal("organizer1"));

            assertEquals(GameVisibility.PROTECTED, result.getVisibility());
        }

        @Test
        void updatesStatEntryMode() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");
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

            Game result = gameService.updateGame(request, createPrincipal("organizer1"));

            assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
        }

        @Test
        void authorizationCheck_passesGameOwnershipEnricher() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");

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

            gameService.updateGame(request, createPrincipal("user1"));

            // captor.getValue() returns the last captured call (the UPDATE check)
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_owner_id"));
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_editor_ids"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateGameRequest request = createOmittedUpdateRequest(1L);

            assertThrows(AccessDeniedException.class, () -> gameService.updateGame(request, createPrincipal("user1")));
        }

        @Test
        void notFound_throwsResourceNotFound() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            UpdateGameRequest request = createOmittedUpdateRequest(999L);

            assertThrows(
                    ResourceNotFoundException.class, () -> gameService.updateGame(request, createPrincipal("user1")));
        }

        @Test
        void startDateAfterEndDate_throwsIllegalState() {
            Game game = createGame(1L, "organizer1");
            game.setEndDate(Instant.parse("2025-01-01T00:00:00Z"));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");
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
                    IllegalStateException.class, () -> gameService.updateGame(request, createPrincipal("organizer1")));
        }

        @Test
        void endDateBeforeStartDate_throwsIllegalState() {
            Game game = createGame(1L, "organizer1");
            game.setStartDate(Instant.parse("2025-06-01T00:00:00Z"));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");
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
                    IllegalStateException.class, () -> gameService.updateGame(request, createPrincipal("organizer1")));
        }

        @Test
        void visibilityOmitted_doesNotChangeVisibility() {
            Game game = createGame(1L, "organizer1");
            game.setVisibility(GameVisibility.PUBLIC);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateGameRequest request = createOmittedUpdateRequest(1L);

            Game result = gameService.updateGame(request, createPrincipal("organizer1"));

            assertEquals(GameVisibility.PUBLIC, result.getVisibility());
        }
    }

    @Nested
    class DeleteGame {

        @Test
        void deletesGame() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            Optional<Game> result = gameService.deleteGame(1L, createPrincipal("organizer1"));

            assertTrue(result.isPresent());
            verify(gameRepository).deleteById(1L);
        }

        @Test
        void authorizationCheck_passesGameOwnershipEnricher() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenAnswer(invocation -> {
                        PermissionActionsOnResource check = invocation.getArgument(1);
                        PlaygroundResourceAction requested =
                                check.getResourceActions().iterator().next();
                        return Map.of(requested, true);
                    });

            gameService.deleteGame(1L, createPrincipal("user1"));

            // captor.getValue() returns the last captured call (the DELETE check)
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_owner_id"));
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_editor_ids"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThrows(AccessDeniedException.class, () -> gameService.deleteGame(1L, createPrincipal("user1")));
        }

        @Test
        void notFound_returnsEmptyOptional() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            Optional<Game> result = gameService.deleteGame(999L, createPrincipal("user1"));

            assertTrue(result.isEmpty());
            verify(gameRepository, never()).deleteById(any());
        }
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

    private Game createGame(Long id, String createdBy) {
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

    private void stubOwnershipResolve(Long gameId, String ownerId) {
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
