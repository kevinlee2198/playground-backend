package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;

import com.wilton.playground.common.core.LivestreamStatus;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.LivestreamRepository;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.LivestreamService;
import com.wilton.playground.core.service.dto.EndLivestreamRequest;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LivestreamServiceImpl implements LivestreamService {
    private final LivestreamRepository livestreamRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final GameRepository gameRepository;
    private final PermissionService permissionService;
    private final GameParticipantUserIdResolver gameParticipantUserIdResolver;

    private static final String LIVESTREAM_ENTITY_NAME = "livestream";

    @Autowired
    public LivestreamServiceImpl(
            LivestreamRepository livestreamRepository,
            PlaygroundUserRepository playgroundUserRepository,
            GameRepository gameRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver) {
        this.livestreamRepository = livestreamRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Livestream> getLivestreamsForGame(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal) {
        return livestreamRepository.findByGame_Id(gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public Livestream startLivestream(StartLivestreamRequest request, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(request.getGameId())
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", request.getGameId()));
        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());

        canUserPerformActionStrict(
                permissionService,
                principal,
                LIVESTREAM_ENTITY_NAME,
                null,
                PlaygroundResourceAction.START,
                ResourceAttributeEnrichers.gameContext(game.getCreatedBy(), List.copyOf(participantUserIds)));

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

        ResourceAttributeEnricher enricher = () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put("livestream_creator_id", PermissionAttribute.stringValue(livestream.getCreatedBy()));
            attrs.put("game_organizer_id", PermissionAttribute.stringValue(game.getCreatedBy()));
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

        ResourceAttributeEnricher enricher = () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put("livestream_creator_id", PermissionAttribute.stringValue(livestream.getCreatedBy()));
            attrs.put("game_organizer_id", PermissionAttribute.stringValue(game.getCreatedBy()));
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
    public void endLivestreamsByGame(Long gameId) {
        List<Livestream> liveStreams = livestreamRepository.findByGame_IdAndStatus(gameId, LivestreamStatus.LIVE);
        liveStreams.forEach(ls -> ls.setStatus(LivestreamStatus.COMPLETE));
        livestreamRepository.saveAll(liveStreams);
    }

    @Override
    @Transactional
    public void endLivestreamByUserAndGame(String userId, Long gameId) {
        livestreamRepository
                .findByUser_IdAndGame_IdAndStatus(userId, gameId, LivestreamStatus.LIVE)
                .ifPresent(ls -> {
                    ls.setStatus(LivestreamStatus.COMPLETE);
                    livestreamRepository.save(ls);
                });
    }
}
