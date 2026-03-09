package com.wilton.playground.core.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.LivestreamStatus;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.LivestreamRepository;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.LivestreamService;
import com.wilton.playground.core.service.dto.EndLivestreamRequest;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public class LivestreamServiceImplTest {

    private LivestreamService service;

    @Mock
    private LivestreamRepository livestreamRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameParticipantUserIdResolver gameParticipantUserIdResolver;

    @Mock
    private BlockedUserContext blockedUserContext;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LivestreamServiceImpl(
                livestreamRepository,
                playgroundUserRepository,
                gameRepository,
                permissionService,
                gameParticipantUserIdResolver,
                blockedUserContext,
                gameOwnershipResolver);
    }

    @Nested
    class StartLivestream {

        @Test
        void participant_canStartLivestream() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("participant1"));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.START);
            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId("participant1");
            when(playgroundUserRepository.getReferenceById("participant1")).thenReturn(userRef);
            when(livestreamRepository.save(any(Livestream.class))).thenAnswer(inv -> {
                Livestream ls = inv.getArgument(0);
                ls.setId(100L);
                return ls;
            });

            StartLivestreamRequest request = new StartLivestreamRequest();
            request.setGameId(1L);
            request.setTitle("My Stream");

            Livestream result = service.startLivestream(request, createPrincipal("participant1"));

            assertEquals(LivestreamStatus.LIVE, result.getStatus());
            verify(livestreamRepository).save(any(Livestream.class));
        }

        @Test
        void organizer_canStartLivestream() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("participant1"));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.START);
            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId("organizer1");
            when(playgroundUserRepository.getReferenceById("organizer1")).thenReturn(userRef);
            when(livestreamRepository.save(any(Livestream.class))).thenAnswer(inv -> {
                Livestream ls = inv.getArgument(0);
                ls.setId(101L);
                return ls;
            });

            StartLivestreamRequest request = new StartLivestreamRequest();
            request.setGameId(1L);
            request.setTitle("Organizer Stream");

            Livestream result = service.startLivestream(request, createPrincipal("organizer1"));

            assertEquals(LivestreamStatus.LIVE, result.getStatus());
        }

        @Test
        void unrelatedUser_cannotStartLivestream() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("participant1"));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.START);

            StartLivestreamRequest request = new StartLivestreamRequest();
            request.setGameId(1L);
            request.setTitle("Unauthorized Stream");

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.startLivestream(request, createPrincipal("unrelated-user")));

            verify(livestreamRepository, never()).save(any());
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            StartLivestreamRequest request = new StartLivestreamRequest();
            request.setGameId(999L);

            assertThrows(
                    ResourceNotFoundException.class, () -> service.startLivestream(request, createPrincipal("user1")));
        }

        @Test
        void authorizationCheck_passesGameContextEnricher() {
            Game game = createGame(1L, "organizer1");
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L))
                    .thenReturn(Set.of("participant1", "participant2"));
            stubOwnershipResolve(1L, "organizer1");

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.START, true));
            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId("participant1");
            when(playgroundUserRepository.getReferenceById("participant1")).thenReturn(userRef);
            when(livestreamRepository.save(any(Livestream.class))).thenAnswer(inv -> {
                Livestream ls = inv.getArgument(0);
                ls.setId(100L);
                return ls;
            });

            StartLivestreamRequest request = new StartLivestreamRequest();
            request.setGameId(1L);
            request.setTitle("Stream");

            service.startLivestream(request, createPrincipal("participant1"));

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_owner_id"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_editor_ids"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_participant_ids"));
        }
    }

    @Nested
    class EndLivestream {

        @Test
        void streamOwner_canEndOwnLivestream() {
            Game game = createGame(1L, "organizer1");
            Livestream livestream = createLivestream(10L, game, "stream-owner");
            when(livestreamRepository.findById(10L)).thenReturn(Optional.of(livestream));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("stream-owner"));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.END);
            when(livestreamRepository.save(any(Livestream.class))).thenAnswer(inv -> inv.getArgument(0));

            EndLivestreamRequest request = new EndLivestreamRequest();
            request.setId(10L);

            Livestream result = service.endLivestream(request, createPrincipal("stream-owner"));

            assertEquals(LivestreamStatus.COMPLETE, result.getStatus());
        }

        @Test
        void organizer_canEndSomeoneElseLivestream() {
            Game game = createGame(1L, "organizer1");
            Livestream livestream = createLivestream(10L, game, "stream-owner");
            when(livestreamRepository.findById(10L)).thenReturn(Optional.of(livestream));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("stream-owner"));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.END);
            when(livestreamRepository.save(any(Livestream.class))).thenAnswer(inv -> inv.getArgument(0));

            EndLivestreamRequest request = new EndLivestreamRequest();
            request.setId(10L);

            Livestream result = service.endLivestream(request, createPrincipal("organizer1"));

            assertEquals(LivestreamStatus.COMPLETE, result.getStatus());
        }

        @Test
        void unrelatedUser_cannotEndLivestream() {
            Game game = createGame(1L, "organizer1");
            Livestream livestream = createLivestream(10L, game, "stream-owner");
            when(livestreamRepository.findById(10L)).thenReturn(Optional.of(livestream));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("stream-owner"));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.END);

            EndLivestreamRequest request = new EndLivestreamRequest();
            request.setId(10L);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.endLivestream(request, createPrincipal("unrelated-user")));

            verify(livestreamRepository, never()).save(any());
        }

        @Test
        void livestreamNotFound_throwsResourceNotFoundException() {
            when(livestreamRepository.findById(999L)).thenReturn(Optional.empty());

            EndLivestreamRequest request = new EndLivestreamRequest();
            request.setId(999L);

            assertThrows(
                    ResourceNotFoundException.class, () -> service.endLivestream(request, createPrincipal("user1")));
        }

        @Test
        void authorizationCheck_passesLivestreamCreatorAndGameContextAttributes() {
            Game game = createGame(1L, "organizer1");
            Livestream livestream = createLivestream(10L, game, "stream-owner");
            when(livestreamRepository.findById(10L)).thenReturn(Optional.of(livestream));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("participant1"));
            stubOwnershipResolve(1L, "organizer1");

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.END, true));
            when(livestreamRepository.save(any(Livestream.class))).thenAnswer(inv -> inv.getArgument(0));

            EndLivestreamRequest request = new EndLivestreamRequest();
            request.setId(10L);

            service.endLivestream(request, createPrincipal("stream-owner"));

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("livestream_creator_id"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_owner_id"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_editor_ids"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_participant_ids"));
        }
    }

    @Nested
    class UpdateLivestream {

        @Test
        void streamOwner_canUpdateOwnLivestream() {
            Game game = createGame(1L, "organizer1");
            Livestream livestream = createLivestream(10L, game, "stream-owner");
            when(livestreamRepository.findById(10L)).thenReturn(Optional.of(livestream));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("stream-owner"));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(livestreamRepository.save(any(Livestream.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateLivestreamRequest request = new UpdateLivestreamRequest();
            request.setId(10L);
            request.setTitle(org.springframework.graphql.data.ArgumentValue.ofNullable("New Title"));

            Livestream result = service.updateLivestream(request, createPrincipal("stream-owner"));

            assertEquals("New Title", result.getTitle());
        }

        @Test
        void organizer_cannotUpdateSomeoneElsesLivestream() {
            Game game = createGame(1L, "organizer1");
            Livestream livestream = createLivestream(10L, game, "stream-owner");
            when(livestreamRepository.findById(10L)).thenReturn(Optional.of(livestream));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("stream-owner"));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateLivestreamRequest request = new UpdateLivestreamRequest();
            request.setId(10L);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateLivestream(request, createPrincipal("organizer1")));

            verify(livestreamRepository, never()).save(any());
        }

        @Test
        void unrelatedUser_cannotUpdateLivestream() {
            Game game = createGame(1L, "organizer1");
            Livestream livestream = createLivestream(10L, game, "stream-owner");
            when(livestreamRepository.findById(10L)).thenReturn(Optional.of(livestream));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("stream-owner"));
            stubOwnershipResolve(1L, "organizer1");
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            UpdateLivestreamRequest request = new UpdateLivestreamRequest();
            request.setId(10L);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.updateLivestream(request, createPrincipal("unrelated-user")));

            verify(livestreamRepository, never()).save(any());
        }

        @Test
        void livestreamNotFound_throwsResourceNotFoundException() {
            when(livestreamRepository.findById(999L)).thenReturn(Optional.empty());

            UpdateLivestreamRequest request = new UpdateLivestreamRequest();
            request.setId(999L);

            assertThrows(
                    ResourceNotFoundException.class, () -> service.updateLivestream(request, createPrincipal("user1")));
        }

        @Test
        void authorizationCheck_passesLivestreamCreatorAndGameContextAttributes() {
            Game game = createGame(1L, "organizer1");
            Livestream livestream = createLivestream(10L, game, "stream-owner");
            when(livestreamRepository.findById(10L)).thenReturn(Optional.of(livestream));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of("participant1"));
            stubOwnershipResolve(1L, "organizer1");

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.UPDATE, true));
            when(livestreamRepository.save(any(Livestream.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateLivestreamRequest request = new UpdateLivestreamRequest();
            request.setId(10L);

            service.updateLivestream(request, createPrincipal("stream-owner"));

            Map<String, ?> attrs = captor.getValue().getResource().getAttributes();
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("livestream_creator_id"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_owner_id"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_editor_ids"));
            org.junit.jupiter.api.Assertions.assertTrue(attrs.containsKey("game_participant_ids"));
        }
    }

    @Nested
    class EndLivestreamsByGame {

        @Test
        void endsAllLiveStreamsForGame() {
            Game game = createGame(1L, "organizer1");
            Livestream ls1 = createLivestream(10L, game, "user1");
            Livestream ls2 = createLivestream(11L, game, "user2");
            when(livestreamRepository.findByGame_IdAndStatus(eq(1L), eq(LivestreamStatus.LIVE), any(), any(), any()))
                    .thenReturn(Window.from(List.of(ls1, ls2), p -> ScrollPosition.offset()));
            when(livestreamRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

            service.endLivestreamsByGame(1L, createPrincipal("system"));

            assertEquals(LivestreamStatus.COMPLETE, ls1.getStatus());
            assertEquals(LivestreamStatus.COMPLETE, ls2.getStatus());
            verify(livestreamRepository).saveAll(List.of(ls1, ls2));
        }

        @Test
        void noActiveLivestreams_savesEmptyList() {
            when(livestreamRepository.findByGame_IdAndStatus(eq(1L), eq(LivestreamStatus.LIVE), any(), any(), any()))
                    .thenReturn(Window.from(List.of(), p -> ScrollPosition.offset()));
            when(livestreamRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

            service.endLivestreamsByGame(1L, createPrincipal("system"));

            verify(livestreamRepository).saveAll(List.of());
        }
    }

    @Nested
    class EndLivestreamByUserAndGame {

        @Test
        void activeStream_isEnded() {
            Game game = createGame(1L, "organizer1");
            Livestream livestream = createLivestream(10L, game, "user1");
            when(livestreamRepository.findByUser_IdAndGame_IdAndStatus("user1", 1L, LivestreamStatus.LIVE))
                    .thenReturn(Optional.of(livestream));
            when(livestreamRepository.save(any(Livestream.class))).thenAnswer(inv -> inv.getArgument(0));

            service.endLivestreamByUserAndGame("user1", 1L, createPrincipal("system"));

            assertEquals(LivestreamStatus.COMPLETE, livestream.getStatus());
            verify(livestreamRepository).save(livestream);
        }

        @Test
        void noActiveStream_isNoOp() {
            when(livestreamRepository.findByUser_IdAndGame_IdAndStatus("user1", 1L, LivestreamStatus.LIVE))
                    .thenReturn(Optional.empty());

            service.endLivestreamByUserAndGame("user1", 1L, createPrincipal("system"));

            verify(livestreamRepository, never()).save(any());
        }
    }

    @Nested
    class GetLivestreamsForGame {

        @Test
        void alwaysAllowed_returnsAllLivestreams() {
            PlanResourcesResult plan = mock(PlanResourcesResult.class);
            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds(any())).thenReturn(Set.of());

            Livestream ls = createLivestream(1L, createGame(1L, "org"), "streamer1");
            Window<Livestream> expectedWindow = Window.from(List.of(ls), i -> ScrollPosition.offset(), false);
            when(livestreamRepository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

            PlaygroundPrincipal principal = createPrincipal("viewer1");
            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

            Window<Livestream> result = service.getLivestreamsForGame(1L, scrollable, principal);

            assertEquals(1, result.getContent().size());
        }

        @Test
        void alwaysDenied_returnsEmptyWindow() {
            PlanResourcesResult plan = mock(PlanResourcesResult.class);
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds(any())).thenReturn(Set.of());

            PlaygroundPrincipal principal = createPrincipal("viewer1");
            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

            Window<Livestream> result = service.getLivestreamsForGame(1L, scrollable, principal);

            assertTrue(result.isEmpty());
            verify(livestreamRepository, never()).findBy(any(Specification.class), any());
        }

        @Test
        void anonymousUser_returnsAllLivestreams() {
            PlanResourcesResult plan = mock(PlanResourcesResult.class);
            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds("anonymous")).thenReturn(Set.of());

            Livestream ls = createLivestream(1L, createGame(1L, "org"), "streamer1");
            Window<Livestream> expectedWindow = Window.from(List.of(ls), i -> ScrollPosition.offset(), false);
            when(livestreamRepository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

            Window<Livestream> result = service.getLivestreamsForGame(1L, scrollable, null);

            assertEquals(1, result.getContent().size());
        }

        @Test
        void blockedUserContext_isCalledWithPrincipalId() {
            PlanResourcesResult plan = mock(PlanResourcesResult.class);
            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds("viewer1")).thenReturn(Set.of("blocked1"));

            Window<Livestream> emptyWindow = Window.from(Collections.emptyList(), i -> ScrollPosition.offset(), false);
            when(livestreamRepository.findBy(any(Specification.class), any())).thenReturn(emptyWindow);

            PlaygroundPrincipal principal = createPrincipal("viewer1");
            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

            service.getLivestreamsForGame(1L, scrollable, principal);

            verify(blockedUserContext).getBlockedUserIds("viewer1");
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
        game.setGameStatus(GameStatus.IN_PROGRESS);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        game.setCreatedBy(createdBy);
        return game;
    }

    private Livestream createLivestream(Long id, Game game, String createdBy) {
        Livestream livestream = new Livestream();
        livestream.setId(id);
        livestream.setGame(game);
        livestream.setStatus(LivestreamStatus.LIVE);
        livestream.setTitle("Test Stream");
        livestream.setCreatedBy(createdBy);
        return livestream;
    }

    private void stubOwnershipResolve(Long gameId, String ownerId) {
        when(gameOwnershipResolver.resolve(gameId))
                .thenReturn(new GameOwnershipResolver.GameOwnership(ownerId, List.of()));
    }

    private void stubPermissionAllowed(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(action, true));
    }

    private void stubPermissionDenied(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(action, false));
    }
}
