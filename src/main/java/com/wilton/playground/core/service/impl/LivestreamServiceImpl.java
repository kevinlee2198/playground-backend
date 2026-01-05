package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;

import com.wilton.playground.common.core.LivestreamStatus;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.LivestreamRepository;
import com.wilton.playground.core.service.LivestreamService;
import com.wilton.playground.core.service.dto.EndLivestreamRequest;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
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

    private static final String LIVESTREAM_ENTITY_NAME = "livestream";

    @Autowired
    public LivestreamServiceImpl(
            LivestreamRepository livestreamRepository,
            PlaygroundUserRepository playgroundUserRepository,
            GameRepository gameRepository,
            PermissionService permissionService) {
        this.livestreamRepository = livestreamRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Livestream> getLivestreamsForGame(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal) {
        return livestreamRepository.findByGame_Id(gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public Livestream startLivestream(StartLivestreamRequest request, PlaygroundPrincipal principal) {
        canUserPerformActionStrict(
                permissionService, principal, LIVESTREAM_ENTITY_NAME, null, PlaygroundResourceAction.START);

        Livestream livestream = new Livestream();
        livestream.setGame(gameRepository.getReferenceById(request.getGameId()));
        livestream.setUser(playgroundUserRepository.getReferenceById(principal.id()));
        livestream.setStatus(LivestreamStatus.LIVE);
        livestream.setProvider(request.getProvider());
        livestream.setTitle(request.getTitle());
        livestream.setDescription(request.getDescription());
        return livestreamRepository.save(livestream);
    }

    @Override
    @Transactional
    public Livestream endLivestream(EndLivestreamRequest request, PlaygroundPrincipal principal) {
        Livestream livestream = livestreamRepository
                .findByUser_IdAndGame_Id(principal.id(), request.getGameId())
                .orElseThrow(() -> new ResourceNotFoundException(LIVESTREAM_ENTITY_NAME, "userId", principal.id()));
        canUserPerformActionStrict(
                permissionService, principal, LIVESTREAM_ENTITY_NAME, livestream, PlaygroundResourceAction.END);
        livestream.setStatus(LivestreamStatus.COMPLETE);
        return livestreamRepository.save(livestream);
    }
}
