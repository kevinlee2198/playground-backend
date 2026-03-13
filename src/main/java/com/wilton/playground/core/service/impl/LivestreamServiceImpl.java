package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;

import com.wilton.playground.common.core.LivestreamStatus;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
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
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LivestreamServiceImpl implements LivestreamService {
    private final LivestreamRepository livestreamRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final GameRepository gameRepository;
    private final PermissionService permissionService;
    private final GameParticipantUserIdResolver gameParticipantUserIdResolver;
    private final BlockedUserContext blockedUserContext;
    private final GameOwnershipResolver gameOwnershipResolver;

    private static final String LIVESTREAM_ENTITY_NAME = "livestream";

    private static final Map<String, AttributeMapping<Livestream>> LIVESTREAM_ATTR_MAP = Map.of(
            "request.resource.attr.livestream_creator_id",
            new AttributeMapping.PathMapping<>(root -> root.get("createdBy")));

    @Autowired
    public LivestreamServiceImpl(
            LivestreamRepository livestreamRepository,
            PlaygroundUserRepository playgroundUserRepository,
            GameRepository gameRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            BlockedUserContext blockedUserContext,
            GameOwnershipResolver gameOwnershipResolver) {
        this.livestreamRepository = livestreamRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
        this.blockedUserContext = blockedUserContext;
        this.gameOwnershipResolver = gameOwnershipResolver;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Livestream> getLivestreamsForGame(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal) {
        if (principal == null) {
            principal = SecurityUtil.getAnonymousUser();
        }

        Specification<Livestream> baseSpec =
                (root, query, cb) -> cb.equal(root.get("game").get("id"), gameId);

        PermissionPrincipal permPrincipal = SecurityUtil.buildPrincipalWithBlockedIds(principal, blockedUserContext);
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, LIVESTREAM_ENTITY_NAME, "read");
        QueryPlanResult<Livestream> result = JpaQueryPlanAdapter.toSpecification(plan, LIVESTREAM_ATTR_MAP);

        Specification<Livestream> finalSpec =
                switch (result) {
                    case QueryPlanResult.AlwaysDenied<?> denied -> null;
                    case QueryPlanResult.AlwaysAllowed<?> allowed -> baseSpec;
                    case QueryPlanResult.Conditional<Livestream> c -> baseSpec.and(c.specification());
                };

        if (finalSpec == null) {
            return Window.from(Collections.emptyList(), ignored -> ScrollPosition.offset(), false);
        }

        return livestreamRepository.findBy(
                finalSpec,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    @Override
    @Transactional
    public Livestream startLivestream(StartLivestreamRequest request, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(request.getGameId())
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", request.getGameId()));
        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        var ownership = gameOwnershipResolver.resolve(game.getId());

        canUserPerformActionStrict(
                permissionService,
                principal,
                LIVESTREAM_ENTITY_NAME,
                null,
                PlaygroundResourceAction.START,
                ResourceAttributeEnrichers.gameContext(
                        ownership.ownerId(), ownership.editorIds(), List.copyOf(participantUserIds)));

        Livestream livestream = new Livestream();
        livestream.setGame(game);
        livestream.setUser(playgroundUserRepository.getReferenceById(principal.id()));
        livestream.setStatus(LivestreamStatus.LIVE);
        livestream.setProvider(request.getProvider());
        livestream.setTitle(request.getTitle());
        livestream.setDescription(request.getDescription());
        livestream.setStreamUrl(request.getStreamUrl());
        return livestreamRepository.save(livestream);
    }

    @Override
    @Transactional
    public Livestream endLivestream(EndLivestreamRequest request, PlaygroundPrincipal principal) {
        Livestream livestream = livestreamRepository
                .findById(request.getId())
                .orElseThrow(() -> new ResourceNotFoundException(LIVESTREAM_ENTITY_NAME, "id", request.getId()));
        Game game = livestream.getGame();
        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        var ownership = gameOwnershipResolver.resolve(game.getId());

        ResourceAttributeEnricher enricher = () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put("livestream_creator_id", PermissionAttribute.stringValue(livestream.getCreatedBy()));
            attrs.put("game_owner_id", PermissionAttribute.stringValue(ownership.ownerId()));
            attrs.put("game_editor_ids", ResourceAttributeEnrichers.toUserIdList(ownership.editorIds()));
            attrs.put(
                    "game_participant_ids",
                    PermissionAttribute.listValue(participantUserIds.stream()
                            .map(PermissionAttribute::stringValue)
                            .toList()));
            return attrs;
        };

        canUserPerformActionStrict(
                permissionService,
                principal,
                LIVESTREAM_ENTITY_NAME,
                livestream,
                PlaygroundResourceAction.END,
                enricher);

        livestream.setStatus(LivestreamStatus.COMPLETE);
        return livestreamRepository.save(livestream);
    }

    @Override
    @Transactional
    public Livestream updateLivestream(UpdateLivestreamRequest request, PlaygroundPrincipal principal) {
        Livestream livestream = livestreamRepository
                .findById(request.getId())
                .orElseThrow(() -> new ResourceNotFoundException(LIVESTREAM_ENTITY_NAME, "id", request.getId()));
        Game game = livestream.getGame();
        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        var ownership = gameOwnershipResolver.resolve(game.getId());

        ResourceAttributeEnricher enricher = () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put("livestream_creator_id", PermissionAttribute.stringValue(livestream.getCreatedBy()));
            attrs.put("game_owner_id", PermissionAttribute.stringValue(ownership.ownerId()));
            attrs.put("game_editor_ids", ResourceAttributeEnrichers.toUserIdList(ownership.editorIds()));
            attrs.put(
                    "game_participant_ids",
                    PermissionAttribute.listValue(participantUserIds.stream()
                            .map(PermissionAttribute::stringValue)
                            .toList()));
            return attrs;
        };

        canUserPerformActionStrict(
                permissionService,
                principal,
                LIVESTREAM_ENTITY_NAME,
                livestream,
                PlaygroundResourceAction.UPDATE,
                enricher);

        callIfNotOmitted(request.getTitle(), livestream::setTitle);
        callIfNotOmitted(request.getDescription(), livestream::setDescription);

        return livestreamRepository.save(livestream);
    }

    @Override
    @Transactional
    public void endLivestreamsByGame(Long gameId, PlaygroundPrincipal principal) {
        var s = Scrollable.unbounded();
        Window<Livestream> liveStreams = livestreamRepository.findByGame_IdAndStatus(
                gameId, LivestreamStatus.LIVE, s.position(), s.limit(), s.sort());
        liveStreams.forEach(ls -> ls.setStatus(LivestreamStatus.COMPLETE));
        livestreamRepository.saveAll(liveStreams.getContent());
    }

    @Override
    @Transactional
    public void endLivestreamByUserAndGame(String userId, Long gameId, PlaygroundPrincipal principal) {
        livestreamRepository
                .findByUser_IdAndGame_IdAndStatus(userId, gameId, LivestreamStatus.LIVE)
                .ifPresent(ls -> {
                    ls.setStatus(LivestreamStatus.COMPLETE);
                    livestreamRepository.save(ls);
                });
    }
}
