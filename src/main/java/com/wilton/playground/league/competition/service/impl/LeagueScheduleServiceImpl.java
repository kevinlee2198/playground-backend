package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import com.wilton.playground.league.exception.BatchCapExceededException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

@Service
class LeagueScheduleServiceImpl implements LeagueScheduleService {

    private static final Logger log = LoggerFactory.getLogger(LeagueScheduleServiceImpl.class);

    private final ScheduledGameCreator scheduledGameCreator;
    private final LeagueRepository leagueRepository;
    private final LeagueTeamRepository teamRepository;
    private final LeagueTeamPlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final GameSideRepository gameSideRepository;
    private final LeaguePermissionContext permissionContext;
    private final LeagueGameReadGate leagueGameReadGate;
    private final GameWriteGate gameWriteGate;
    private final GameCommands gameCommands;

    @Autowired
    LeagueScheduleServiceImpl(
            ScheduledGameCreator scheduledGameCreator,
            LeagueRepository leagueRepository,
            LeagueTeamRepository teamRepository,
            LeagueTeamPlayerRepository playerRepository,
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            LeaguePermissionContext permissionContext,
            LeagueGameReadGate leagueGameReadGate,
            GameWriteGate gameWriteGate,
            GameCommands gameCommands) {
        this.scheduledGameCreator = scheduledGameCreator;
        this.leagueRepository = leagueRepository;
        this.teamRepository = teamRepository;
        this.playerRepository = playerRepository;
        this.gameRepository = gameRepository;
        this.gameSideRepository = gameSideRepository;
        this.permissionContext = permissionContext;
        this.leagueGameReadGate = leagueGameReadGate;
        this.gameWriteGate = gameWriteGate;
        this.gameCommands = gameCommands;
    }

    @Override
    public Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal) {
        return scheduledGameCreator.create(request, principal);
    }

    @Override
    public CreateScheduledGamesServiceResult createScheduledGames(
            List<CreateScheduledGameRequest> requests, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(requests) || requests.size() > MAX_SCHEDULED_GAMES_BATCH) {
            int submitted = requests == null ? 0 : requests.size();
            throw new BatchCapExceededException(submitted, MAX_SCHEDULED_GAMES_BATCH);
        }
        List<CreateScheduledGamesServiceResult.Item> items = new ArrayList<>(requests.size());
        for (int i = 0; i < requests.size(); i++) {
            CreateScheduledGameRequest row = requests.get(i);
            try {
                Game game = scheduledGameCreator.create(row, principal);
                items.add(new CreateScheduledGamesServiceResult.Item.Success(i, game));
            } catch (Exception e) {
                items.add(new CreateScheduledGamesServiceResult.Item.Failure(i, e));
            }
        }
        return new CreateScheduledGamesServiceResult(items);
    }

    @Override
    @Transactional
    public GameSide refreshSideFromTeam(Long sideId, PlaygroundPrincipal principal) {
        Long gameId = gameSideRepository.findGameIdById(sideId).orElseThrow(() -> sideNotFound(sideId));
        try {
            gameRepository
                    .findLeagueIdById(gameId)
                    .flatMap(leagueRepository::findAuthRowById)
                    .ifPresent(league -> permissionContext.assertOwnerAdmin(
                            principal,
                            permissionContext.leagueResource(league.getId(), league.getVisibility()),
                            OwnerType.LEAGUE,
                            league.getId(),
                            PlaygroundResourceAction.UPDATE));
        } catch (InsufficientLeagueRoleException e) {
            leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
            throw e;
        }
        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(() -> sideNotFound(sideId));
        Long leagueTeamId = gameSideRepository.findLeagueTeamIdById(sideId).orElseThrow(() -> sideNotFound(sideId));

        Long leagueId = locked.game().getLeagueId();
        League league = leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
        permissionContext.assertLeagueAdmin(principal, league, PlaygroundResourceAction.UPDATE);
        if (locked.isParentArchived()) {
            throw new LeagueArchivedException(leagueId);
        }

        LeagueTeam leagueTeam = teamRepository.findById(leagueTeamId).orElseThrow(() -> sideNotFound(sideId));
        Set<Long> userIds = playerRepository.findUserIdsOnTeam(leagueTeamId);
        GameSide side = gameCommands.refreshSide(locked, sideId, leagueTeam.getName(), leagueTeam.getColor(), userIds);
        log.debug("Refreshed side {} from league team {} ({} members)", sideId, leagueTeamId, userIds.size());
        return side;
    }

    private static ResourceNotFoundException sideNotFound(Long id) {
        return new ResourceNotFoundException("game-side", "id", id);
    }
}
