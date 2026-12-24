package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.domain.MediaType;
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
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import com.wilton.playground.core.service.exception.DuplicateMediaException;
import com.wilton.playground.core.service.exception.GameNotInProgressException;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import dev.cerbos.sdk.PlanResourcesResult;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameMediaServiceImpl implements GameMediaService {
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
    private final GameService gameService;
    private final GameMediaCreateCheck gameMediaCreateCheck;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    GameMediaServiceImpl(
            GameMediaRepository gameMediaRepository,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            UrlResolutionService urlResolutionService,
            ResolveUrlRateLimiter resolveUrlRateLimiter,
            LinkSubmissionRateLimiter linkSubmissionRateLimiter,
            ResourceService resourceService,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver,
            GameService gameService,
            GameMediaCreateCheck gameMediaCreateCheck,
            GameEventPublisher gameEventPublisher) {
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
        this.gameService = gameService;
        this.gameMediaCreateCheck = gameMediaCreateCheck;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    public UrlResolutionResult resolveUrl(String rawUrl, Long gameId, PlaygroundPrincipal principal) {
        Game game = requireReadableGame(gameId, principal);
        authorizeCreateAction(game, principal);
        validateGameStatusForMedia(game);
        resolveUrlRateLimiter.checkRateLimit(principal.id());

        UrlResolutionResult result = urlResolutionService.resolve(rawUrl);

        checkForDuplicateUrl(result.resolvedUrl(), gameId);

        return result;
    }

    @Override
    @Transactional
    public GameMedia addGameMediaLink(UrlResolutionResult resolution, Long gameId, PlaygroundPrincipal principal) {
        Game game = requireReadableGame(gameId, principal);
        authorizeCreateAction(game, principal);
        validateGameStatusForMedia(game);
        linkSubmissionRateLimiter.checkRateLimit(principal.id(), gameId);

        checkForDuplicateUrl(resolution.resolvedUrl(), gameId);

        GameMedia gameMedia = new GameMedia();
        gameMedia.setGame(game);
        gameMedia.setAddedBy(playgroundUserRepository.getReferenceById(principal.id()));
        gameMedia.setType(resolution.type());
        gameMedia.setSource(resolution.source());
        gameMedia.setUrl(resolution.resolvedUrl());
        gameMedia.setTitle(resolution.title());
        gameMedia.setThumbnailUrl(resolution.thumbnailUrl());
        gameMedia.setEmbedUrl(resolution.embedUrl());

        try {
            return saveAndPush(gameMedia);
        } catch (DataIntegrityViolationException e) {
            Optional<GameMedia> existing = gameMediaRepository.findByUrlAndGame_Id(resolution.resolvedUrl(), gameId);
            Long existingId = existing.map(GameMedia::getId).orElse(null);
            throw new DuplicateMediaException("This URL has already been added to this game", existingId);
        }
    }

    @Override
    @Transactional
    public GameMedia confirmUploadedMedia(Long resourceId, PlaygroundPrincipal principal) {
        ResourceMetadata pending =
                resourceService.lockPendingUpload(resourceId, UploadPurpose.GAME_MEDIA, null, principal);
        Game game = requireReadableGame(pending.getOwnerEntityId(), principal);
        authorizeCreateAction(game, principal);
        validateGameStatusForMedia(game);
        ResourceMetadata resource = resourceService.verifyAndPromote(pending, null);

        MediaType type = determineMediaTypeFromMime(resource.getId(), resource.getMimeType());

        GameMedia gameMedia = new GameMedia();
        gameMedia.setGame(game);
        gameMedia.setAddedBy(playgroundUserRepository.getReferenceById(principal.id()));
        gameMedia.setType(type);
        gameMedia.setSource(MediaSource.UPLOAD);
        gameMedia.setUrl(resource.getKey());
        gameMedia.setResource(resource);

        return saveAndPush(gameMedia);
    }

    @Override
    @Transactional
    public void deleteGameMedia(Long id, PlaygroundPrincipal principal) {
        GameMedia gameMedia = lockGameMediaOrThrow(id);
        authorizeDelete(gameMedia, principal);

        ResourceMetadata resource = gameMedia.getResource();
        boolean shouldDeleteResource = gameMedia.getSource() == MediaSource.UPLOAD && resource != null;

        gameMediaRepository.delete(gameMedia);

        if (shouldDeleteResource) {
            resourceService.deleteForOwningModule(resource.getId());
        }
        gameEventPublisher.pushGameUpdated(gameMedia.getGame().getId());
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

    private GameMedia saveAndPush(GameMedia gameMedia) {
        GameMedia saved = gameMediaRepository.save(gameMedia);
        gameEventPublisher.pushGameUpdated(gameMedia.getGame().getId());
        return saved;
    }

    private GameMedia lockGameMediaOrThrow(Long id) {
        return gameMediaRepository
                .findWithLockById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_MEDIA_ENTITY_NAME, "id", id));
    }

    private void authorizeDelete(GameMedia gameMedia, PlaygroundPrincipal principal) {
        Game game = gameMedia.getGame();
        Set<Long> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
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
    }

    private Game requireReadableGame(Long gameId, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_ENTITY_NAME, "id", gameId));
        if (!gameService.isReadable(game, principal)) {
            logDenied(principal, gameId, PlaygroundResourceAction.READ, "NOT_FOUND");
            throw new ResourceNotFoundException(GAME_ENTITY_NAME, "id", gameId);
        }
        return game;
    }

    private void validateGameStatusForMedia(Game game) {
        GameStatus status = game.getGameStatus();
        if (!MEDIA_ADD_STATUSES.contains(status)) {
            throw new GameNotInProgressException(
                    "Media can only be added to games that are in progress, complete or finalized. Current status: "
                            + status);
        }
    }

    private static void logDenied(
            PlaygroundPrincipal principal, Long gameId, PlaygroundResourceAction action, String outcome) {
        log.warn(
                "authz_denied principalId={} kind={} id={} action={} outcome={}",
                principal.id(),
                GAME_ENTITY_NAME,
                gameId,
                action,
                outcome);
    }

    private void authorizeCreateAction(Game game, PlaygroundPrincipal principal) {
        if (!gameMediaCreateCheck.allows(game, principal)) {
            logDenied(principal, game.getId(), PlaygroundResourceAction.CREATE, "DENIED");
            throw new AccessDeniedException("User cannot CREATE on " + GAME_MEDIA_ENTITY_NAME);
        }
    }

    private void checkForDuplicateUrl(String url, Long gameId) {
        gameMediaRepository.findByUrlAndGame_Id(url, gameId).ifPresent(existing -> {
            throw new DuplicateMediaException("This URL has already been added to this game", existing.getId());
        });
    }

    private MediaType determineMediaTypeFromMime(Long resourceId, String mimeType) {
        FileFormat format = FileFormat.fromMime(mimeType)
                .orElseThrow(() ->
                        new IllegalStateException("Stored resource " + resourceId + " has a non-canonical MIME type"));
        return format.category() == FileFormat.Category.VIDEO ? MediaType.VIDEO : MediaType.IMAGE;
    }
}
