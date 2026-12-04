package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
public class LeagueGameReadGate {

    private static final Logger log = LoggerFactory.getLogger(LeagueGameReadGate.class);

    private static final String GAME_KIND = "game";

    private final GameService gameService;
    private final LeagueRepository leagueRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    public LeagueGameReadGate(
            GameService gameService,
            LeagueRepository leagueRepository,
            TeamInstanceRepository teamInstanceRepository,
            LeaguePermissionContext permissionContext) {
        this.gameService = gameService;
        this.leagueRepository = leagueRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.permissionContext = permissionContext;
    }

    public Game requireReadableLeagueGame(Long gameId, PlaygroundPrincipal principal) {
        Game game = readableGame(gameId, principal).orElseThrow(() -> new GameNotFoundException(gameId));
        if (game.getLeagueId() == null) {
            throw new GameNotFoundException(gameId);
        }
        League league =
                leagueRepository.findById(game.getLeagueId()).orElseThrow(() -> new GameNotFoundException(gameId));
        List<Long> sourceTeamIds = teamInstanceRepository.findByGame_IdIn(List.of(gameId)).stream()
                .map(TeamInstance::getSourceTeamId)
                .filter(Objects::nonNull)
                .toList();
        permissionContext.requireReadable(
                principal,
                permissionContext.gameResultResource(gameId, league, sourceTeamIds),
                () -> new GameNotFoundException(gameId));
        return game;
    }

    private Optional<Game> readableGame(Long gameId, PlaygroundPrincipal principal) {
        try {
            return gameService.getGame(gameId, principal);
        } catch (AccessDeniedException e) {
            log.warn(
                    "authz_denied principalId={} kind={} id={} action=READ outcome=NOT_FOUND",
                    principal.id(),
                    GAME_KIND,
                    gameId);
            return Optional.empty();
        }
    }
}
