package com.wilton.playground.game.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.game.GameStateConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Livestream;
import com.wilton.playground.domain.game.LivestreamId;
import com.wilton.playground.game.repository.LivestreamRepository;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.LivestreamService;
import com.wilton.playground.game.service.dto.LivestreamSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class LivestreamServiceImpl implements LivestreamService {
    private final LivestreamRepository livestreamRepository;
    private final GameService gameService;

    @Autowired
    public LivestreamServiceImpl(LivestreamRepository livestreamRepository, GameService gameService) {
        this.livestreamRepository = livestreamRepository;
        this.gameService = gameService;
    }

    @Override
    public Optional<Livestream> getLivestream(Long gameId, String streamer) {
        return livestreamRepository.findById(new LivestreamId(gameId, streamer));
    }

    @Override
    public Map<Long, List<Livestream>> getLivestreamsByGameIds(Set<Long> gameIds) {
        return livestreamRepository.findAllByGame_IdIn(gameIds)
                .stream()
                .collect(Collectors.groupingBy(livestream -> livestream.getGame().getId()));
    }

    @Override
    public Page<Livestream> getLivestreamsByGameIds(List<Long> gameIds, Pageable pageable) {
        return livestreamRepository.findAllByGame_IdIn(gameIds, pageable);
    }

    @Override
    @Transactional
    public Livestream saveLivestream(Jwt principal, LivestreamSaveRequest livestreamSaveRequest) {
        Game game = gameService.getGame(livestreamSaveRequest.getGameId())
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", livestreamSaveRequest.getGameId()));
        if (!GameStateConstants.GameState.LIVE.equals(game.getGameState())) {
            throw new IllegalStateException("Game with id " + livestreamSaveRequest.getGameId() + " is not in correct state to start livestream");
        }

        Livestream livestream = new Livestream();
        livestream.setId(new LivestreamId(game.getId(), SecurityUtil.getPrincipalEmail(principal)));
        livestream.setUrl(livestreamSaveRequest.getUrl().toString());
        livestream.setStartDate(livestreamSaveRequest.getStartDate());
        livestream.setGame(game);

        return livestreamRepository.save(livestream);
    }

    @Override
    public Livestream endLivestream(Jwt principal, Long gameId) {
        String streamer = SecurityUtil.getPrincipalEmail(principal);
        Livestream livestream = getLivestream(gameId, streamer).orElseThrow(() -> new ResourceNotFoundException("livestream", "id", streamer + " " + gameId));
        livestream.setEndDate(Instant.now());
        return livestreamRepository.save(livestream);
    }
}
