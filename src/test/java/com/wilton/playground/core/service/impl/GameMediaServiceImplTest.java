package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.domain.MediaType;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.LinkSubmissionRateLimiter;
import com.wilton.playground.core.service.ResolveUrlRateLimiter;
import com.wilton.playground.core.service.UrlResolutionService;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import com.wilton.playground.core.service.exception.DuplicateMediaException;
import com.wilton.playground.core.service.exception.GameNotInProgressException;
import com.wilton.playground.core.service.exception.RateLimitExceededException;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import dev.cerbos.sdk.PlanResourcesResult;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.security.access.AccessDeniedException;

class GameMediaServiceImplTest {

    private GameMediaService service;

    @Mock
    private GameMediaRepository gameMediaRepository;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private UrlResolutionService urlResolutionService;

    @Mock
    private ResolveUrlRateLimiter resolveUrlRateLimiter;

    @Mock
    private LinkSubmissionRateLimiter linkSubmissionRateLimiter;

    @Mock
    private ResourceService resourceService;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameParticipantUserIdResolver gameParticipantUserIdResolver;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameService gameService;

    @Mock
    private BlockedUserContext blockedUserContext;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private PlanResourcesResult plan;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(gameService.isReadable(any(Game.class), any(PlaygroundPrincipal.class)))
                .thenReturn(true);
        when(gameMediaRepository.findWithLockById(any()))
                .thenAnswer(inv -> gameMediaRepository.findById(inv.getArgument(0)));
        service = new GameMediaServiceImpl(
                gameMediaRepository,
                gameRepository,
                playgroundUserRepository,
                urlResolutionService,
                resolveUrlRateLimiter,
                linkSubmissionRateLimiter,
                resourceService,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver,
                gameService,
                new GameMediaCreateCheck(permissionService, gameParticipantUserIdResolver, gameOwnershipResolver),
                gameEventPublisher);
    }

    @Nested
    class ResolveUrl {

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.resolveUrl("https://example.com", 999L, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void gameStatusNotInMediaAddStatuses_throwsGameNotInProgressException() {
            Game game = createGame(1L, GameStatus.SCHEDULED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            assertThatThrownBy(() -> service.resolveUrl("https://example.com", 1L, TestConstants.principal(1L)))
                    .isInstanceOf(GameNotInProgressException.class);
        }

        @Test
        void unreadableGame_throwsGameNotFound_beforeAuthz() {
            Game game = createGame(1L, GameStatus.SCHEDULED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            when(gameService.isReadable(any(Game.class), any(PlaygroundPrincipal.class)))
                    .thenReturn(false);

            assertThatThrownBy(() -> service.resolveUrl("https://example.com", 1L, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("game");
            verifyNoInteractions(gameParticipantUserIdResolver, permissionService);
        }

        @Test
        void createDenied_onScheduledGame_throwsAccessDenied_notGameNotInProgress() {
            Game game = createGame(1L, GameStatus.SCHEDULED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            assertThatThrownBy(() -> service.resolveUrl("https://example.com", 1L, TestConstants.principal(1L)))
                    .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        void cancelledGame_throwsGameNotInProgress() {
            Game game = createGame(1L, GameStatus.CANCELLED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            assertThatThrownBy(() -> service.resolveUrl("https://example.com", 1L, TestConstants.principal(1L)))
                    .isInstanceOf(GameNotInProgressException.class);
        }

        @Test
        void finalizedGame_isAccepted() {
            Game game = createGame(1L, GameStatus.FINALIZED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            UrlResolutionResult resolved = new UrlResolutionResult(
                    MediaType.LINK, MediaSource.CUSTOM_URL, "https://example.com", null, null, null, null, null, null);
            when(urlResolutionService.resolve("https://example.com")).thenReturn(resolved);

            UrlResolutionResult result = service.resolveUrl("https://example.com", 1L, TestConstants.principal(1L));

            assertThat(result.resolvedUrl()).isEqualTo("https://example.com");
        }

        @Test
        void cerbosDeniesCreateAction_throwsAccessDeniedException() {
            Game game = createGame(1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            assertThatThrownBy(() -> service.resolveUrl("https://example.com", 1L, TestConstants.principal(1L)))
                    .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        void rateLimitExceeded_throwsRateLimitExceededException() {
            Game game = createGame(1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            doThrow(new RateLimitExceededException("Rate limited", 60))
                    .when(resolveUrlRateLimiter)
                    .checkRateLimit(1L);

            assertThatThrownBy(() -> service.resolveUrl("https://example.com", 1L, TestConstants.principal(1L)))
                    .isInstanceOf(RateLimitExceededException.class);
        }

        @Test
        void duplicateUrlFound_throwsDuplicateMediaException() {
            Game game = createGame(1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            UrlResolutionResult resolved = new UrlResolutionResult(
                    MediaType.VIDEO,
                    MediaSource.YOUTUBE,
                    "https://www.youtube.com/watch?v=abc",
                    "Title",
                    null,
                    null,
                    null,
                    null,
                    null);
            when(urlResolutionService.resolve("https://example.com")).thenReturn(resolved);

            GameMedia existing = new GameMedia();
            existing.setId(42L);
            when(gameMediaRepository.findByUrlAndGame_Id("https://www.youtube.com/watch?v=abc", 1L))
                    .thenReturn(Optional.of(existing));

            assertThatThrownBy(() -> service.resolveUrl("https://example.com", 1L, TestConstants.principal(1L)))
                    .isInstanceOf(DuplicateMediaException.class)
                    .satisfies(ex -> assertThat(((DuplicateMediaException) ex).getExistingGameMediaId())
                            .isEqualTo(42L));
        }

        @Test
        void success_returnsUrlResolutionResult() {
            Game game = createGame(1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            UrlResolutionResult resolved = new UrlResolutionResult(
                    MediaType.VIDEO,
                    MediaSource.YOUTUBE,
                    "https://www.youtube.com/watch?v=abc",
                    "Title",
                    "Description",
                    "https://img.youtube.com/thumb.jpg",
                    "https://www.youtube.com/embed/abc",
                    560,
                    315);
            when(urlResolutionService.resolve("https://youtube.com/watch?v=abc"))
                    .thenReturn(resolved);
            when(gameMediaRepository.findByUrlAndGame_Id("https://www.youtube.com/watch?v=abc", 1L))
                    .thenReturn(Optional.empty());

            UrlResolutionResult result =
                    service.resolveUrl("https://youtube.com/watch?v=abc", 1L, TestConstants.principal(1L));

            assertThat(result.type()).isEqualTo(MediaType.VIDEO);
            assertThat(result.source()).isEqualTo(MediaSource.YOUTUBE);
            assertThat(result.resolvedUrl()).isEqualTo("https://www.youtube.com/watch?v=abc");
        }
    }

    @Nested
    class AddGameMediaLink {

        private UrlResolutionResult createVideoResolution() {
            return new UrlResolutionResult(
                    MediaType.VIDEO,
                    MediaSource.YOUTUBE,
                    "https://www.youtube.com/watch?v=abc123",
                    "Video Title",
                    null,
                    "https://img.youtube.com/vi/abc123/hqdefault.jpg",
                    "https://www.youtube.com/embed/abc123",
                    480,
                    270);
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.addGameMediaLink(createResolution(), 999L, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void gameStatusNotInMediaAddStatuses_throwsGameNotInProgressException() {
            Game game = createGame(1L, GameStatus.SCHEDULED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            assertThatThrownBy(() -> service.addGameMediaLink(createResolution(), 1L, TestConstants.principal(1L)))
                    .isInstanceOf(GameNotInProgressException.class);
        }

        @Test
        void unreadableGame_throwsGameNotFound_beforeAuthz() {
            Game game = createGame(1L, GameStatus.SCHEDULED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            when(gameService.isReadable(any(Game.class), any(PlaygroundPrincipal.class)))
                    .thenReturn(false);

            assertThatThrownBy(() -> service.addGameMediaLink(createResolution(), 1L, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("game");
            verifyNoInteractions(gameParticipantUserIdResolver, permissionService);
        }

        @Test
        void createDenied_onScheduledGame_throwsAccessDenied_notGameNotInProgress() {
            Game game = createGame(1L, GameStatus.SCHEDULED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            assertThatThrownBy(() -> service.addGameMediaLink(createResolution(), 1L, TestConstants.principal(1L)))
                    .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        void cancelledGame_throwsGameNotInProgress() {
            Game game = createGame(1L, GameStatus.CANCELLED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            assertThatThrownBy(() -> service.addGameMediaLink(createResolution(), 1L, TestConstants.principal(1L)))
                    .isInstanceOf(GameNotInProgressException.class);
        }

        @Test
        void finalizedGame_isAccepted() {
            Game game = createGame(1L, GameStatus.FINALIZED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            when(gameMediaRepository.findByUrlAndGame_Id("https://example.com", 1L))
                    .thenReturn(Optional.empty());
            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);
            when(gameMediaRepository.save(any(GameMedia.class))).thenAnswer(inv -> inv.getArgument(0));

            GameMedia result = service.addGameMediaLink(createResolution(), 1L, TestConstants.principal(1L));

            assertThat(result.getGame()).isSameAs(game);
        }

        @Test
        void rateLimitExceeded_throwsRateLimitExceededException() {
            Game game = createGame(1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);
            doThrow(new RateLimitExceededException("Rate limited", 3600))
                    .when(linkSubmissionRateLimiter)
                    .checkRateLimit(1L, 1L);

            assertThatThrownBy(() -> service.addGameMediaLink(createResolution(), 1L, TestConstants.principal(1L)))
                    .isInstanceOf(RateLimitExceededException.class);
        }

        @Test
        void duplicateUrl_throwsDuplicateMediaException() {
            Game game = createGame(1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            GameMedia existing = new GameMedia();
            existing.setId(42L);
            when(gameMediaRepository.findByUrlAndGame_Id("https://example.com", 1L))
                    .thenReturn(Optional.of(existing));

            assertThatThrownBy(() -> service.addGameMediaLink(createResolution(), 1L, TestConstants.principal(1L)))
                    .isInstanceOf(DuplicateMediaException.class);
        }

        @Test
        void success_createsAndReturnsGameMedia() {
            Game game = createGame(1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            when(gameMediaRepository.findByUrlAndGame_Id("https://example.com", 1L))
                    .thenReturn(Optional.empty());

            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);
            when(gameMediaRepository.save(any(GameMedia.class))).thenAnswer(inv -> {
                GameMedia gm = inv.getArgument(0);
                gm.setId(100L);
                return gm;
            });

            GameMedia result = service.addGameMediaLink(createResolution(), 1L, TestConstants.principal(1L));

            assertThat(result.getId()).isEqualTo(100L);
            assertThat(result.getType()).isEqualTo(MediaType.LINK);
            assertThat(result.getSource()).isEqualTo(MediaSource.CUSTOM_URL);
            assertThat(result.getUrl()).isEqualTo("https://example.com");
            assertThat(result.getTitle()).isEqualTo("Example Title");
            assertThat(result.getDescription()).isEqualTo("Example Description");
            assertThat(result.getThumbnailUrl()).isEqualTo("https://example.com/thumb.jpg");
        }

        @Test
        void success_persistsOEmbedMetadataForVideo() {
            Game game = createGame(1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            when(gameMediaRepository.findByUrlAndGame_Id("https://www.youtube.com/watch?v=abc123", 1L))
                    .thenReturn(Optional.empty());

            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);
            when(gameMediaRepository.save(any(GameMedia.class))).thenAnswer(inv -> {
                GameMedia gm = inv.getArgument(0);
                gm.setId(101L);
                return gm;
            });

            GameMedia result = service.addGameMediaLink(createVideoResolution(), 1L, TestConstants.principal(1L));

            assertThat(result.getId()).isEqualTo(101L);
            assertThat(result.getType()).isEqualTo(MediaType.VIDEO);
            assertThat(result.getSource()).isEqualTo(MediaSource.YOUTUBE);
            assertThat(result.getUrl()).isEqualTo("https://www.youtube.com/watch?v=abc123");
            assertThat(result.getTitle()).isEqualTo("Video Title");
            assertThat(result.getThumbnailUrl()).isEqualTo("https://img.youtube.com/vi/abc123/hqdefault.jpg");
            assertThat(result.getEmbedUrl()).isEqualTo("https://www.youtube.com/embed/abc123");
            assertThat(result.getEmbedWidth()).isEqualTo(480);
            assertThat(result.getEmbedHeight()).isEqualTo(270);
        }

        @Test
        void dataIntegrityViolation_throwsDuplicateMediaException() {
            Game game = createGame(1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            when(gameMediaRepository.findByUrlAndGame_Id("https://example.com", 1L))
                    .thenReturn(Optional.empty());

            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);
            when(gameMediaRepository.save(any(GameMedia.class)))
                    .thenThrow(new DataIntegrityViolationException("unique constraint violation"));

            GameMedia existing = new GameMedia();
            existing.setId(42L);
            when(gameMediaRepository.findByUrlAndGame_Id("https://example.com", 1L))
                    .thenReturn(Optional.empty())
                    .thenReturn(Optional.of(existing));

            assertThatThrownBy(() -> service.addGameMediaLink(createResolution(), 1L, TestConstants.principal(1L)))
                    .isInstanceOf(DuplicateMediaException.class);
        }
    }

    @Nested
    class ConfirmUploadedMedia {

        private final PlaygroundPrincipal principal = TestConstants.principal(1L);

        private ResourceMetadata stubPendingUpload(GameStatus gameStatus, String mimeType, String key) {
            ResourceMetadata pending = new ResourceMetadata();
            pending.setId(10L);
            pending.setPurpose(UploadPurpose.GAME_MEDIA);
            pending.setOwnerEntityId(1L);
            pending.setMimeType(mimeType);
            pending.setKey(key);
            when(resourceService.lockPendingUpload(10L, UploadPurpose.GAME_MEDIA, null, principal))
                    .thenReturn(pending);
            when(resourceService.verifyAndPromote(pending, null)).thenReturn(pending);

            when(gameRepository.findById(1L)).thenReturn(Optional.of(createGame(1L, gameStatus)));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.CREATE);

            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);
            when(gameMediaRepository.save(any(GameMedia.class))).thenAnswer(inv -> {
                GameMedia gm = inv.getArgument(0);
                gm.setId(100L);
                return gm;
            });
            return pending;
        }

        @Test
        void locksAsGameUpload() {
            stubPendingUpload(GameStatus.IN_PROGRESS, "image/jpeg", "game-media/1/photo.jpg");

            service.confirmUploadedMedia(10L, principal);

            verify(resourceService).lockPendingUpload(10L, UploadPurpose.GAME_MEDIA, null, principal);
        }

        @Test
        void order_lock_read_authz_status_promote_save() {
            ResourceMetadata pending = stubPendingUpload(GameStatus.IN_PROGRESS, "image/jpeg", "game-media/1/p.jpg");

            service.confirmUploadedMedia(10L, principal);

            InOrder inOrder = inOrder(resourceService, gameService, permissionService, gameMediaRepository);
            inOrder.verify(resourceService).lockPendingUpload(10L, UploadPurpose.GAME_MEDIA, null, principal);
            inOrder.verify(gameService).isReadable(any(Game.class), eq(principal));
            inOrder.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            inOrder.verify(resourceService).verifyAndPromote(pending, null);
            inOrder.verify(gameMediaRepository).save(any(GameMedia.class));
        }

        @Test
        void unreadableGame_throwsGameNotFound_neverPromotes() {
            stubPendingUpload(GameStatus.IN_PROGRESS, "image/jpeg", "game-media/1/photo.jpg");
            when(gameService.isReadable(any(Game.class), any(PlaygroundPrincipal.class)))
                    .thenReturn(false);

            assertThatThrownBy(() -> service.confirmUploadedMedia(10L, principal))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("game");
            verifyNoInteractions(permissionService);
            verify(resourceService, never()).verifyAndPromote(any(), any());
            verify(gameMediaRepository, never()).save(any());
        }

        @Test
        void createDenied_throwsAccessDenied_neverPromotes() {
            stubPendingUpload(GameStatus.IN_PROGRESS, "image/jpeg", "game-media/1/photo.jpg");
            stubPermissionDenied(PlaygroundResourceAction.CREATE);

            assertThatThrownBy(() -> service.confirmUploadedMedia(10L, principal))
                    .isInstanceOf(AccessDeniedException.class);
            verify(resourceService, never()).verifyAndPromote(any(), any());
            verify(gameMediaRepository, never()).save(any());
        }

        @Test
        void scheduledGame_throwsGameNotInProgress_neverPromotes() {
            stubPendingUpload(GameStatus.SCHEDULED, "image/jpeg", "game-media/1/photo.jpg");

            assertThatThrownBy(() -> service.confirmUploadedMedia(10L, principal))
                    .isInstanceOf(GameNotInProgressException.class);
            verify(resourceService, never()).verifyAndPromote(any(), any());
            verify(gameMediaRepository, never()).save(any());
        }

        @Test
        void finalizedGame_createsImageMedia() {
            stubPendingUpload(GameStatus.FINALIZED, "image/jpeg", "game-media/1/photo.jpg");

            GameMedia result = service.confirmUploadedMedia(10L, principal);

            assertThat(result.getGame().getId()).isEqualTo(1L);
            assertThat(result.getType()).isEqualTo(MediaType.IMAGE);
            assertThat(result.getSource()).isEqualTo(MediaSource.UPLOAD);
            assertThat(result.getUrl()).isEqualTo("game-media/1/photo.jpg");
        }

        @Test
        void videoMimeType_createsVideoMedia() {
            stubPendingUpload(GameStatus.IN_PROGRESS, "video/mp4", "game-media/1/clip.mp4");

            GameMedia result = service.confirmUploadedMedia(10L, principal);

            assertThat(result.getType()).isEqualTo(MediaType.VIDEO);
            assertThat(result.getSource()).isEqualTo(MediaSource.UPLOAD);
        }

        @Test
        void confirmUploadedMedia_quicktime_isVideo() {
            stubPendingUpload(GameStatus.IN_PROGRESS, "video/quicktime", "game-media/1/clip.mov");

            assertThat(service.confirmUploadedMedia(10L, principal).getType()).isEqualTo(MediaType.VIDEO);
        }

        @Test
        void confirmUploadedMedia_gif_isImage() {
            stubPendingUpload(GameStatus.IN_PROGRESS, "image/gif", "game-media/1/a.gif");

            assertThat(service.confirmUploadedMedia(10L, principal).getType()).isEqualTo(MediaType.IMAGE);
        }

        @Test
        void confirmUploadedMedia_unparseableType_throwsIllegalState() {
            stubPendingUpload(GameStatus.IN_PROGRESS, "application/pdf", "game-media/1/a.pdf");

            assertThatThrownBy(() -> service.confirmUploadedMedia(10L, principal))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("10")
                    .hasMessageNotContaining("game-media/1/a.pdf");
            verify(gameMediaRepository, never()).save(any());
        }

        @Test
        void resourceFkIsSet() {
            stubPendingUpload(GameStatus.IN_PROGRESS, "image/png", "game-media/1/img.png");

            GameMedia result = service.confirmUploadedMedia(10L, principal);

            assertThat(result.getResource().getId()).isEqualTo(10L);
        }
    }

    @Nested
    class DeleteGameMedia {

        @Test
        void notFound_throwsResourceNotFoundException() {
            when(gameMediaRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.deleteGameMedia(999L, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void cerbosDeniesDelete_throwsAccessDeniedException() {
            GameMedia gameMedia = createGameMedia(10L, MediaType.LINK, MediaSource.CUSTOM_URL, 1L);
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(gameMedia));
            stubParticipantsAndOwnership(1L);
            stubPermissionDenied(PlaygroundResourceAction.DELETE);

            assertThatThrownBy(() -> service.deleteGameMedia(10L, TestConstants.principal(1L)))
                    .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        void uploadSource_deletesGameMediaThenResourceViaOwningModule() {
            ResourceMetadata resource = new ResourceMetadata();
            resource.setId(20L);

            GameMedia gameMedia = createGameMedia(10L, MediaType.IMAGE, MediaSource.UPLOAD, 1L);
            gameMedia.setResource(resource);
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(gameMedia));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            PlaygroundPrincipal principal = TestConstants.principal(1L);
            service.deleteGameMedia(10L, principal);

            InOrder inOrder = inOrder(gameMediaRepository, resourceService);
            inOrder.verify(gameMediaRepository).delete(gameMedia);
            inOrder.verify(resourceService).deleteForOwningModule(20L);
            verify(resourceService, never()).deleteResource(any(), any());
        }

        @Test
        void externalSource_deletesOnlyGameMedia() {
            GameMedia gameMedia = createGameMedia(10L, MediaType.VIDEO, MediaSource.YOUTUBE, 1L);
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(gameMedia));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.DELETE);

            service.deleteGameMedia(10L, TestConstants.principal(1L));

            verify(resourceService, never()).deleteResource(any(), any());
            verify(gameMediaRepository).delete(gameMedia);
        }
    }

    @Nested
    class LivestreamLifecycle {

        @Test
        void startLivestream_success() {
            Game game = createGame(1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.START);

            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);
            when(gameMediaRepository.save(any(GameMedia.class))).thenAnswer(inv -> {
                GameMedia gm = inv.getArgument(0);
                gm.setId(100L);
                return gm;
            });

            StartLivestreamRequest request = new StartLivestreamRequest(
                    1L, MediaSource.YOUTUBE, "My Stream", "Description", "https://youtube.com/live/abc", null);

            GameMedia result = service.startLivestream(request, TestConstants.principal(1L));

            assertThat(result.getType()).isEqualTo(MediaType.LIVESTREAM);
            assertThat(result.getLastHeartbeatAt()).isNotNull();
        }

        @Test
        void startLivestream_gameNotInProgress_throwsException() {
            Game game = createGame(1L, GameStatus.SCHEDULED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));

            StartLivestreamRequest request = new StartLivestreamRequest(
                    1L, MediaSource.YOUTUBE, "My Stream", null, "https://youtube.com/live/abc", null);

            assertThatThrownBy(() -> service.startLivestream(request, TestConstants.principal(1L)))
                    .isInstanceOf(GameNotInProgressException.class);
        }

        @Test
        void startLivestream_unreadableGame_isNotFound_beforeTheStatusCheck() {
            Game game = createGame(1L, GameStatus.SCHEDULED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            when(gameService.isReadable(any(Game.class), any(PlaygroundPrincipal.class)))
                    .thenReturn(false);

            StartLivestreamRequest request = new StartLivestreamRequest(
                    1L, MediaSource.YOUTUBE, "My Stream", null, "https://youtube.com/live/abc", null);

            assertThatThrownBy(() -> service.startLivestream(request, TestConstants.principal(2L)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("game");
            verifyNoInteractions(permissionService, gameParticipantUserIdResolver, gameOwnershipResolver);
            verify(gameMediaRepository, never()).save(any());
        }

        @Test
        void startLivestream_concurrentStart_throwsDataIntegrityViolation() {
            Game game = createGame(1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.START);

            PlaygroundUser userRef = new PlaygroundUser();
            userRef.setId(1L);
            when(playgroundUserRepository.getReferenceById(1L)).thenReturn(userRef);
            when(gameMediaRepository.save(any(GameMedia.class)))
                    .thenThrow(new DataIntegrityViolationException("unique constraint"));

            StartLivestreamRequest request = new StartLivestreamRequest(
                    1L, MediaSource.YOUTUBE, "My Stream", null, "https://youtube.com/live/abc", null);

            assertThatThrownBy(() -> service.startLivestream(request, TestConstants.principal(1L)))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void endLivestream_success() {
            GameMedia gameMedia = createGameMedia(10L, MediaType.LIVESTREAM, MediaSource.YOUTUBE, 1L);
            gameMedia.setLastHeartbeatAt(Instant.now());
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(gameMedia));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);
            when(gameMediaRepository.save(any(GameMedia.class))).thenAnswer(inv -> inv.getArgument(0));

            GameMedia result = service.endLivestream(10L, TestConstants.principal(1L));

            assertThat(result.getType()).isEqualTo(MediaType.VIDEO);
            assertThat(result.getLastHeartbeatAt()).isNull();
        }

        @Test
        void endLivestream_alreadyVideo_returnsAsIs() {
            GameMedia gameMedia = createGameMedia(10L, MediaType.VIDEO, MediaSource.YOUTUBE, 1L);
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(gameMedia));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);

            GameMedia result = service.endLivestream(10L, TestConstants.principal(1L));

            assertThat(result).isSameAs(gameMedia);
            assertThat(result.getType()).isEqualTo(MediaType.VIDEO);
            verify(permissionService)
                    .hasPermission(
                            any(PermissionPrincipal.class),
                            argThat((PermissionActionsOnResource request) ->
                                    request.getResourceActions().equals(Set.of(PlaygroundResourceAction.END))));
            verify(gameMediaRepository, never()).save(any());
        }

        @Test
        void endLivestream_alreadyVideo_notAuthorized_isRefused_returnsNothing() {
            GameMedia gameMedia = createGameMedia(10L, MediaType.VIDEO, MediaSource.YOUTUBE, 1L);
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(gameMedia));
            stubParticipantsAndOwnership(1L);
            stubPermissionDenied(PlaygroundResourceAction.END);

            assertThatThrownBy(() -> service.endLivestream(10L, TestConstants.principal(2L)))
                    .isInstanceOf(AccessDeniedException.class);
            verify(gameMediaRepository, never()).save(any());
        }

        @ParameterizedTest
        @EnumSource(
                value = MediaType.class,
                names = {"IMAGE", "LINK"})
        void endLivestream_notALivestream_refused_unchanged(MediaType type) {
            GameMedia gameMedia = createGameMedia(10L, type, MediaSource.UPLOAD, 1L);
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(gameMedia));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);

            assertThatThrownBy(() -> service.endLivestream(10L, TestConstants.principal(1L)))
                    .isInstanceOfSatisfying(InvalidInputException.class, e -> {
                        assertThat(e.getField()).isNull();
                        assertThat(e.getCode()).isEqualTo("NOT_A_LIVESTREAM");
                        assertThat(e.getMessage()).isEqualTo("NOT_A_LIVESTREAM");
                    });
            assertThat(gameMedia.getType()).isEqualTo(type);
            verify(gameMediaRepository, never()).save(any());
        }

        @Test
        void endLivestream_image_notAuthorized_throwsAccessDenied() {
            GameMedia gameMedia = createGameMedia(10L, MediaType.IMAGE, MediaSource.UPLOAD, 1L);
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(gameMedia));
            stubParticipantsAndOwnership(1L);
            stubPermissionDenied(PlaygroundResourceAction.END);

            assertThatThrownBy(() -> service.endLivestream(10L, TestConstants.principal(2L)))
                    .isInstanceOf(AccessDeniedException.class);
            verify(gameMediaRepository, never()).save(any());
        }

        @Test
        void endLivestream_notFound_throwsResourceNotFoundException() {
            when(gameMediaRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.endLivestream(999L, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void updateLivestream_success() {
            GameMedia gameMedia = createGameMedia(10L, MediaType.LIVESTREAM, MediaSource.YOUTUBE, 1L);
            gameMedia.setTitle("Old Title");
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(gameMedia));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameMediaRepository.save(any(GameMedia.class))).thenAnswer(inv -> inv.getArgument(0));

            UpdateLivestreamRequest request = new UpdateLivestreamRequest();
            request.setId(10L);
            request.setTitle(ArgumentValue.ofNullable("New Title"));

            GameMedia result = service.updateLivestream(request, TestConstants.principal(1L));

            assertThat(result.getTitle()).isEqualTo("New Title");
        }

        @Test
        void updateLivestream_notFound_throwsResourceNotFoundException() {
            when(gameMediaRepository.findById(999L)).thenReturn(Optional.empty());

            UpdateLivestreamRequest request = new UpdateLivestreamRequest();
            request.setId(999L);

            assertThatThrownBy(() -> service.updateLivestream(request, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void livestreamHeartbeat_success() {
            GameMedia gameMedia = createGameMedia(10L, MediaType.LIVESTREAM, MediaSource.YOUTUBE, 1L);
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(gameMedia));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.HEARTBEAT);
            when(gameMediaRepository.updateHeartbeat(eq(10L), any(Instant.class)))
                    .thenReturn(1);

            GameMedia result = service.livestreamHeartbeat(10L, TestConstants.principal(1L));

            assertThat(result.getId()).isEqualTo(10L);
        }

        @Test
        void livestreamHeartbeat_alreadyEnded_throwsResourceNotFoundException() {
            GameMedia gameMedia = createGameMedia(10L, MediaType.LIVESTREAM, MediaSource.YOUTUBE, 1L);
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(gameMedia));
            stubParticipantsAndOwnership(1L);
            stubPermissionAllowed(PlaygroundResourceAction.HEARTBEAT);
            when(gameMediaRepository.updateHeartbeat(eq(10L), any(Instant.class)))
                    .thenReturn(0);

            assertThatThrownBy(() -> service.livestreamHeartbeat(10L, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void endLivestreamsByGame_callsBulkUpdate() {
            when(gameMediaRepository.endLivestreamsByGameId(1L)).thenReturn(2);

            service.endLivestreamsByGame(1L);

            verify(gameMediaRepository).endLivestreamsByGameId(1L);
        }
    }

    @Nested
    class GameUpdates {

        private final PlaygroundPrincipal principal = TestConstants.principal(1L);

        @BeforeEach
        void allowEverything() {
            when(gameRepository.findById(1L)).thenReturn(Optional.of(createGame(1L, GameStatus.IN_PROGRESS)));
            stubParticipantsAndOwnership(1L);
            when(permissionService.hasPermission(
                            any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                    .thenAnswer(inv -> inv.<PermissionActionsOnResource>getArgument(1).getResourceActions().stream()
                            .collect(Collectors.toMap(Function.identity(), _ -> true)));
            when(gameMediaRepository.save(any(GameMedia.class))).thenAnswer(inv -> inv.getArgument(0));
        }

        @Test
        void addGameMediaLink_pushesOneGameUpdate() {
            service.addGameMediaLink(createResolution(), 1L, principal);

            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void confirmUploadedMedia_pushesOneGameUpdate() {
            ResourceMetadata pending = new ResourceMetadata();
            pending.setId(10L);
            pending.setOwnerEntityId(1L);
            pending.setMimeType("image/jpeg");
            when(resourceService.lockPendingUpload(10L, UploadPurpose.GAME_MEDIA, null, principal))
                    .thenReturn(pending);
            when(resourceService.verifyAndPromote(pending, null)).thenReturn(pending);

            service.confirmUploadedMedia(10L, principal);

            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void deleteGameMedia_pushesOneGameUpdate() {
            stubMedia(MediaType.LINK);

            service.deleteGameMedia(10L, principal);

            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void startLivestream_pushesOneGameUpdate() {
            service.startLivestream(
                    new StartLivestreamRequest(1L, MediaSource.TWITCH, "Final", null, "https://twitch.tv/final", null),
                    principal);

            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void endLivestream_pushesOneGameUpdate_andNoneWhenItHadEnded() {
            stubMedia(MediaType.LIVESTREAM);

            service.endLivestream(10L, principal);
            service.endLivestream(10L, principal);

            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void updateLivestream_pushesAGameUpdateOnlyForANewTitleOrDescription() {
            GameMedia media = stubMedia(MediaType.LIVESTREAM);
            media.setTitle("Final");
            UpdateLivestreamRequest request = new UpdateLivestreamRequest();
            request.setId(10L);

            service.updateLivestream(request, principal);
            request.setTitle(ArgumentValue.ofNullable("Final"));
            request.setDescription(ArgumentValue.ofNullable(null));
            service.updateLivestream(request, principal);
            verifyNoInteractions(gameEventPublisher);

            request.setTitle(ArgumentValue.ofNullable("Semi-final"));
            service.updateLivestream(request, principal);
            verify(gameEventPublisher, times(1)).pushGameUpdated(1L);

            request.setDescription(ArgumentValue.ofNullable("From court two"));
            service.updateLivestream(request, principal);
            verify(gameEventPublisher, times(2)).pushGameUpdated(1L);
        }

        @Test
        void livestreamHeartbeat_pushesNothing() {
            stubMedia(MediaType.LIVESTREAM);
            when(gameMediaRepository.updateHeartbeat(eq(10L), any(Instant.class)))
                    .thenReturn(1);

            service.livestreamHeartbeat(10L, principal);

            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void endLivestreamsByGame_pushesAGameUpdateOnlyWhenALivestreamEnded() {
            when(gameMediaRepository.endLivestreamsByGameId(1L)).thenReturn(1, 0);

            service.endLivestreamsByGame(1L);
            service.endLivestreamsByGame(1L);

            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        private GameMedia stubMedia(MediaType type) {
            GameMedia media = createGameMedia(10L, type, MediaSource.TWITCH, 1L);
            when(gameMediaRepository.findById(10L)).thenReturn(Optional.of(media));
            return media;
        }
    }

    @Nested
    class GetGameMedia {

        @Test
        void alwaysAllowed_returnsAllMedia() {
            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            GameMedia gm = createGameMedia(1L, MediaType.IMAGE, MediaSource.UPLOAD, 1L);
            Window<GameMedia> expectedWindow = Window.from(List.of(gm), i -> ScrollPosition.offset(), false);
            when(gameMediaRepository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

            PlaygroundPrincipal principal = TestConstants.principal(2L);
            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

            Window<GameMedia> result = service.getGameMedia(1L, scrollable, principal, blockedUserContext);

            assertThat(result.getContent()).hasSize(1);
        }

        @Test
        void alwaysDenied_returnsEmptyWindow() {
            when(plan.isAlwaysAllowed()).thenReturn(false);
            when(plan.isAlwaysDenied()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of());

            PlaygroundPrincipal principal = TestConstants.principal(2L);
            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

            Window<GameMedia> result = service.getGameMedia(1L, scrollable, principal, blockedUserContext);

            assertThat(result.isEmpty()).isTrue();
            verify(gameMediaRepository, never()).findBy(any(Specification.class), any());
        }

        @Test
        void anonymousUser_returnsMedia() {
            when(plan.isAlwaysAllowed()).thenReturn(true);
            when(permissionService.planResources(any(PermissionPrincipal.class), any(), any()))
                    .thenReturn(plan);

            GameMedia gm = createGameMedia(1L, MediaType.IMAGE, MediaSource.UPLOAD, 1L);
            Window<GameMedia> expectedWindow = Window.from(List.of(gm), i -> ScrollPosition.offset(), false);
            when(gameMediaRepository.findBy(any(Specification.class), any())).thenReturn(expectedWindow);

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by("id"));

            Window<GameMedia> result = service.getGameMedia(1L, scrollable, null, null);

            assertThat(result.getContent()).hasSize(1);
        }
    }

    private Game createGame(Long id, GameStatus status) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(status);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        game.setCreatedBy(1L);
        return game;
    }

    private UrlResolutionResult createResolution() {
        return new UrlResolutionResult(
                MediaType.LINK,
                MediaSource.CUSTOM_URL,
                "https://example.com",
                "Example Title",
                "Example Description",
                "https://example.com/thumb.jpg",
                null,
                null,
                null);
    }

    private GameMedia createGameMedia(Long id, MediaType type, MediaSource source, Long createdBy) {
        Game game = createGame(1L, GameStatus.IN_PROGRESS);
        GameMedia gameMedia = new GameMedia();
        gameMedia.setId(id);
        gameMedia.setGame(game);
        gameMedia.setType(type);
        gameMedia.setSource(source);
        gameMedia.setUrl("https://example.com/media");
        gameMedia.setCreatedBy(createdBy);
        return gameMedia;
    }

    private void stubParticipantsAndOwnership(Long gameId) {
        when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId)).thenReturn(Set.of(1L));
        when(gameOwnershipResolver.resolve(gameId)).thenReturn(new GameOwnershipResolver.GameOwnership(1L, List.of()));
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
