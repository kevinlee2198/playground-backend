package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
class LeagueGameReadGate {

    private static final Logger log = LoggerFactory.getLogger(LeagueGameReadGate.class);

    private static final String GAME_KIND = "game";

    private final GameService gameService;
    private final LeagueRepository leagueRepository;
    private final GameSideRepository gameSideRepository;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    LeagueGameReadGate(
            GameService gameService,
            LeagueRepository leagueRepository,
            GameSideRepository gameSideRepository,
            LeaguePermissionContext permissionContext) {
        this.gameService = gameService;
        this.leagueRepository = leagueRepository;
        this.gameSideRepository = gameSideRepository;
        this.permissionContext = permissionContext;
    }

    public void requireReadableLeagueGame(Long gameId, PlaygroundPrincipal principal) {
        Game game = readableGame(gameId, principal).orElseThrow(GameNotFoundException::new);
        if (game.getLeagueId() == null) {
            throw new GameNotFoundException();
        }
        League league = leagueRepository.findById(game.getLeagueId()).orElseThrow(GameNotFoundException::new);
        List<Long> leagueTeamIds = gameSideRepository.findLeagueTeamIdsByGameId(gameId);
        permissionContext.requireReadable(
                principal,
                permissionContext.gameResultResource(gameId, league, leagueTeamIds),
                GameNotFoundException::new);
    }

    private Optional<Game> readableGame(Long gameId, PlaygroundPrincipal principal) {
        try {
            return gameService.getGame(gameId, principal);
        } catch (AccessDeniedException e) {
            SecurityUtil.logDenied(log, principal, GAME_KIND, gameId, PlaygroundResourceAction.READ, "NOT_FOUND");
            return Optional.empty();
        }
    }
}
