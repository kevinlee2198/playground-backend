package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.MediaSource;
import com.wilton.playground.common.core.MediaType;
import com.wilton.playground.common.core.UrlResolutionErrorCode;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.file.domain.ResourceMetadata;
import com.wilton.playground.common.file.service.ResourceService;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.LinkSubmissionRateLimiter;
import com.wilton.playground.core.service.ResolveUrlRateLimiter;
import com.wilton.playground.core.service.UrlResolutionService;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import com.wilton.playground.core.service.exception.DuplicateMediaException;
import com.wilton.playground.core.service.exception.GameNotInProgressException;
import com.wilton.playground.core.service.exception.UrlResolutionException;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import dev.cerbos.sdk.PlanResourcesResult;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameMediaServiceImpl implements GameMediaService {
    private static final Logger log = LoggerFactory.getLogger(GameMediaServiceImpl.class);

    private static final String GAME_MEDIA_ENTITY_NAME = "game_media";
    private static final String GAME_ENTITY_NAME = "game";

    private static final Map<String, AttributeMapping<GameMedia>> GAME_MEDIA_ATTR_MAP = Map.of(
            "request.resource.attr.game_media_creator_id",
            new AttributeMapping.PathMapping<>(root -> root.get("createdBy")));

    private final GameMediaRepository gameMediaRepository;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final UrlResolutionService urlResolutionService;
    private final ResolveUrlRateLimiter resolveUrlRateLimiter;
    private final LinkSubmissionRateLimiter linkSubmissionRateLimiter;
    private final ResourceService resourceService;
    private final PermissionService permissionService;
    private final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    private final GameOwnershipResolver gameOwnershipResolver;

    @Autowired
    public GameMediaServiceImpl(
            GameMediaRepository gameMediaRepository,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            UrlResolutionService urlResolutionService,
            ResolveUrlRateLimiter resolveUrlRateLimiter,
            LinkSubmissionRateLimiter linkSubmissionRateLimiter,
            ResourceService resourceService,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver) {
        this.gameMediaRepository = gameMediaRepository;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.urlResolutionService = urlResolutionService;
        this.resolveUrlRateLimiter = resolveUrlRateLimiter;
        this.linkSubmissionRateLimiter = linkSubmissionRateLimiter;
        this.resourceService = resourceService;
        this.permissionService = permissionService;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.gameOwnershipResolver = gameOwnershipResolver;
    }

    @Override
    @Transactional(readOnly = true)
    public UrlResolutionResult resolveUrl(String rawUrl, Long gameId, PlaygroundPrincipal principal) {
        Game game = findGameOrThrow(gameId);
        validateGameStatusForMedia(game);
        authorizeCreateAction(game, principal);
        resolveUrlRateLimiter.checkRateLimit(principal.id());

        UrlResolutionResult result = urlResolutionService.resolve(rawUrl);

        checkForDuplicateUrl(result.resolvedUrl(), gameId);

        return result;
    }

    @Override
    @Transactional
    public GameMedia addGameMediaLink(String url, Long gameId, PlaygroundPrincipal principal) {
        Game game = findGameOrThrow(gameId);
        validateGameStatusForMedia(game);
        authorizeCreateAction(game, principal);
        linkSubmissionRateLimiter.checkRateLimit(principal.id(), gameId);

        // Lightweight SSRF re-validation: a malicious client could skip resolveUrl and call
        // this mutation directly with a private IP URL. Verify scheme and hostname before
        // proceeding. The full redirect-following and oEmbed fetch are NOT repeated here.
        urlResolutionService.validateUrl(url);

        checkForDuplicateUrl(url, gameId);

        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new UrlResolutionException("Invalid URL format", UrlResolutionErrorCode.UNSUPPORTED_FORMAT);
        }

        String host = uri.getHost();
        MediaSource source = detectProviderFromHost(host);
        MediaType type = source == MediaSource.CUSTOM_URL ? MediaType.LINK : MediaType.VIDEO;

        GameMedia gameMedia = new GameMedia();
        gameMedia.setGame(game);
        gameMedia.setAddedBy(playgroundUserRepository.getReferenceById(principal.id()));
        gameMedia.setType(type);
        gameMedia.setSource(source);
        gameMedia.setUrl(url);

        try {
            return gameMediaRepository.save(gameMedia);
        } catch (DataIntegrityViolationException e) {
            Optional<GameMedia> existing = gameMediaRepository.findByUrlAndGame_Id(url, gameId);
            Long existingId = existing.map(GameMedia::getId).orElse(null);
            throw new DuplicateMediaException("This URL has already been added to this game", existingId);
        }
    }

    @Override
    @Transactional
    public GameMedia createGameMediaForUpload(ResourceMetadata resource, Long gameId, PlaygroundPrincipal principal) {
        Game game = findGameOrThrow(gameId);

        MediaType type = determineMediaTypeFromMime(resource.getMimeType());

        GameMedia gameMedia = new GameMedia();
        gameMedia.setGame(game);
        gameMedia.setAddedBy(playgroundUserRepository.getReferenceById(principal.id()));
        gameMedia.setType(type);
        gameMedia.setSource(MediaSource.UPLOAD);
        gameMedia.setUrl(resource.getKey());
        gameMedia.setResource(resource);

        return gameMediaRepository.save(gameMedia);
    }

    @Override
    @Transactional
    public void deleteGameMedia(Long id, PlaygroundPrincipal principal) {
        GameMedia gameMedia = gameMediaRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_MEDIA_ENTITY_NAME, "id", id));

        Game game = gameMedia.getGame();
        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        var ownership = gameOwnershipResolver.resolve(game.getId());

        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_MEDIA_ENTITY_NAME,
                gameMedia,
                PlaygroundResourceAction.DELETE,
                ResourceAttributeEnrichers.gameMediaContext(
                        gameMedia.getCreatedBy(),
                        ownership.ownerId(),
                        ownership.editorIds(),
                        List.copyOf(participantUserIds)));

        if (gameMedia.getSource() == MediaSource.UPLOAD) {
            gameMedia.getResource().ifPresent(resource -> resourceService.deleteResource(resource.getId(), principal));
        }

        gameMediaRepository.delete(gameMedia);
    }

    @Override
    @Transactional
    public GameMedia startLivestream(StartLivestreamRequest request, PlaygroundPrincipal principal) {
        Game game = findGameOrThrow(request.gameId());
        validateGameStatusForLivestream(game);

        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        var ownership = gameOwnershipResolver.resolve(game.getId());

        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_MEDIA_ENTITY_NAME,
                null,
                PlaygroundResourceAction.START,
                ResourceAttributeEnrichers.gameContext(
                        ownership.ownerId(), ownership.editorIds(), List.copyOf(participantUserIds)));

        GameMedia gameMedia = new GameMedia();
        gameMedia.setGame(game);
        gameMedia.setAddedBy(playgroundUserRepository.getReferenceById(principal.id()));
        gameMedia.setType(MediaType.LIVESTREAM);
        gameMedia.setSource(request.source() != null ? request.source() : MediaSource.CUSTOM_URL);
        gameMedia.setUrl(request.url() != null ? request.url() : "");
        gameMedia.setTitle(request.title());
        gameMedia.setDescription(request.description());
        gameMedia.setEmbedUrl(request.embedUrl());
        gameMedia.setLastHeartbeatAt(Instant.now());

        try {
            return gameMediaRepository.save(gameMedia);
        } catch (DataIntegrityViolationException e) {
            throw new DataIntegrityViolationException(
                    "A livestream is already active for this game. Only one livestream per game is allowed.", e);
        }
    }

    @Override
    @Transactional
    public GameMedia endLivestream(Long id, PlaygroundPrincipal principal) {
        GameMedia gameMedia = gameMediaRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_MEDIA_ENTITY_NAME, "id", id));

        // If already VIDEO (e.g., race between manual end and heartbeat timeout),
        // return as-is without error
        if (gameMedia.getType() == MediaType.VIDEO) {
            return gameMedia;
        }

        Game game = gameMedia.getGame();
        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        var ownership = gameOwnershipResolver.resolve(game.getId());

        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_MEDIA_ENTITY_NAME,
                gameMedia,
                PlaygroundResourceAction.END,
                ResourceAttributeEnrichers.gameMediaContext(
                        gameMedia.getCreatedBy(),
                        ownership.ownerId(),
                        ownership.editorIds(),
                        List.copyOf(participantUserIds)));

        gameMedia.setType(MediaType.VIDEO);
        gameMedia.setLastHeartbeatAt(null);

        return gameMediaRepository.save(gameMedia);
    }

    @Override
    @Transactional
    public GameMedia updateLivestream(UpdateLivestreamRequest request, PlaygroundPrincipal principal) {
        GameMedia gameMedia = gameMediaRepository
                .findById(request.getId())
                .orElseThrow(() -> new ResourceNotFoundException(GAME_MEDIA_ENTITY_NAME, "id", request.getId()));

        Game game = gameMedia.getGame();
        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        var ownership = gameOwnershipResolver.resolve(game.getId());

        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_MEDIA_ENTITY_NAME,
                gameMedia,
                PlaygroundResourceAction.UPDATE,
                ResourceAttributeEnrichers.gameMediaContext(
                        gameMedia.getCreatedBy(),
                        ownership.ownerId(),
                        ownership.editorIds(),
                        List.copyOf(participantUserIds)));

        callIfNotOmitted(request.getTitle(), gameMedia::setTitle);
        callIfNotOmitted(request.getDescription(), gameMedia::setDescription);

        return gameMediaRepository.save(gameMedia);
    }

    @Override
    @Transactional
    public GameMedia livestreamHeartbeat(Long id, PlaygroundPrincipal principal) {
        GameMedia gameMedia = gameMediaRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_MEDIA_ENTITY_NAME, "id", id));

        Game game = gameMedia.getGame();
        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        var ownership = gameOwnershipResolver.resolve(game.getId());

        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_MEDIA_ENTITY_NAME,
                gameMedia,
                PlaygroundResourceAction.HEARTBEAT,
                ResourceAttributeEnrichers.gameMediaContext(
                        gameMedia.getCreatedBy(),
                        ownership.ownerId(),
                        ownership.editorIds(),
                        List.copyOf(participantUserIds)));

        int updated = gameMediaRepository.updateHeartbeat(id, Instant.now());
        if (updated == 0) {
            throw new ResourceNotFoundException(GAME_MEDIA_ENTITY_NAME, "id", id);
        }
        return gameMediaRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_MEDIA_ENTITY_NAME, "id", id));
    }

    @Override
    @Transactional
    public void endLivestreamsByGame(Long gameId) {
        int transitioned = gameMediaRepository.endLivestreamsByGameId(gameId);
        if (transitioned > 0) {
            log.info("Ended {} livestream(s) for game {}", transitioned, gameId);
        }
    }

    @Override
    @Transactional
    public void endLivestreamByUserAndGame(String userId, Long gameId) {
        gameMediaRepository
                .findByAddedBy_IdAndGame_IdAndType(userId, gameId, MediaType.LIVESTREAM)
                .ifPresent(gameMedia -> {
                    gameMedia.setType(MediaType.VIDEO);
                    gameMedia.setLastHeartbeatAt(null);
                    gameMediaRepository.save(gameMedia);
                });
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameMedia> getGameMedia(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        if (principal == null) {
            principal = SecurityUtil.getAnonymousUser();
        }

        Specification<GameMedia> baseSpec =
                (root, _, cb) -> cb.equal(root.get("game").get("id"), gameId);

        PermissionPrincipal permPrincipal = SecurityUtil.buildPrincipalWithBlockedIds(principal, blockedUserContext);
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, GAME_MEDIA_ENTITY_NAME, "read");
        QueryPlanResult<GameMedia> result = JpaQueryPlanAdapter.toSpecification(plan, GAME_MEDIA_ATTR_MAP);

        Specification<GameMedia> finalSpec =
                switch (result) {
                    case QueryPlanResult.AlwaysDenied<?> _ -> null;
                    case QueryPlanResult.AlwaysAllowed<?> _ -> baseSpec;
                    case QueryPlanResult.Conditional<GameMedia> c -> baseSpec.and(c.specification());
                };

        if (finalSpec == null) {
            return Window.from(Collections.emptyList(), ignored -> ScrollPosition.keyset(), false);
        }

        return gameMediaRepository.findBy(
                finalSpec,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    private Game findGameOrThrow(Long gameId) {
        return gameRepository
                .findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_ENTITY_NAME, "id", gameId));
    }

    private void validateGameStatusForMedia(Game game) {
        GameStatus status = game.getGameStatus();
        if (status != GameStatus.IN_PROGRESS && status != GameStatus.COMPLETE) {
            throw new GameNotInProgressException(
                    "Media can only be added to games that are in progress or complete. Current status: " + status);
        }
    }

    private void validateGameStatusForLivestream(Game game) {
        if (game.getGameStatus() != GameStatus.IN_PROGRESS) {
            throw new GameNotInProgressException(
                    "Livestreams can only be started for games that are in progress. Current status: "
                            + game.getGameStatus());
        }
    }

    private void authorizeCreateAction(Game game, PlaygroundPrincipal principal) {
        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        var ownership = gameOwnershipResolver.resolve(game.getId());

        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_MEDIA_ENTITY_NAME,
                null,
                PlaygroundResourceAction.CREATE,
                ResourceAttributeEnrichers.gameContext(
                        ownership.ownerId(), ownership.editorIds(), List.copyOf(participantUserIds)));
    }

    private void checkForDuplicateUrl(String url, Long gameId) {
        gameMediaRepository.findByUrlAndGame_Id(url, gameId).ifPresent(existing -> {
            throw new DuplicateMediaException("This URL has already been added to this game", existing.getId());
        });
    }

    private MediaType determineMediaTypeFromMime(String mimeType) {
        if (mimeType == null) {
            return MediaType.IMAGE;
        }
        if (mimeType.startsWith("video/")) {
            return MediaType.VIDEO;
        }
        return MediaType.IMAGE;
    }

    private MediaSource detectProviderFromHost(String host) {
        if (host == null) {
            return MediaSource.CUSTOM_URL;
        }
        String lowerHost = host.toLowerCase();
        return switch (lowerHost) {
            case "youtube.com", "www.youtube.com", "youtu.be", "m.youtube.com" -> MediaSource.YOUTUBE;
            case "twitch.tv", "www.twitch.tv" -> MediaSource.TWITCH;
            case "hudl.com", "www.hudl.com" -> MediaSource.HUDL;
            case "vimeo.com", "www.vimeo.com", "player.vimeo.com" -> MediaSource.VIMEO;
            case "tiktok.com", "www.tiktok.com" -> MediaSource.TIKTOK;
            case "instagram.com", "www.instagram.com" -> MediaSource.INSTAGRAM;
            default -> MediaSource.CUSTOM_URL;
        };
    }
}
