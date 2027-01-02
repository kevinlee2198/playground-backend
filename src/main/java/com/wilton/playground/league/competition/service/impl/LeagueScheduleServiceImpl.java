package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.repository.UniqueIndexes;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.util.Counts;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.GamesMoved;
import com.wilton.playground.core.service.dto.GamesToSchedule;
import com.wilton.playground.core.service.dto.GamesToSchedule.GameToSchedule;
import com.wilton.playground.core.service.dto.GamesToSchedule.LineUp;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.DivisionRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonGameRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.PublishScheduleRequest;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.SeasonInLeague;
import com.wilton.playground.league.competition.service.impl.SeasonSchedules.SeasonSchedule;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class LeagueScheduleServiceImpl implements LeagueScheduleService {

    private static final Logger log = LoggerFactory.getLogger(LeagueScheduleServiceImpl.class);

    private static final int MAX_GAMES_TO_CANCEL = 100;
    private static final int MAX_GAMES_TO_MOVE = 50;
    private static final String RECORD_REQUEST_INDEX = "game_record_request_uidx";

    private final ScheduledGameCreator scheduledGameCreator;
    private final PlayedGameAdder playedGameAdder;
    private final SeasonSchedules seasonSchedules;
    private final LeagueRepository leagueRepository;
    private final SeasonRepository seasonRepository;
    private final DivisionRepository divisionRepository;
    private final LeagueTeamRepository teamRepository;
    private final SeasonGameRepository seasonGameRepository;
    private final LeagueTeamPlayerService leagueTeamPlayerService;
    private final GameCommands gameCommands;
    private final GameWriteGate gameWriteGate;
    private final LeaguePermissionContext permissionContext;
    private final OwnerArchiveGate ownerArchiveGate;
    private final SeasonGamesNews seasonGamesNews;

    @Autowired
    LeagueScheduleServiceImpl(
            ScheduledGameCreator scheduledGameCreator,
            PlayedGameAdder playedGameAdder,
            SeasonSchedules seasonSchedules,
            LeagueRepository leagueRepository,
            SeasonRepository seasonRepository,
            DivisionRepository divisionRepository,
            LeagueTeamRepository teamRepository,
            SeasonGameRepository seasonGameRepository,
            LeagueTeamPlayerService leagueTeamPlayerService,
            GameCommands gameCommands,
            GameWriteGate gameWriteGate,
            LeaguePermissionContext permissionContext,
            OwnerArchiveGate ownerArchiveGate,
            SeasonGamesNews seasonGamesNews) {
        this.scheduledGameCreator = scheduledGameCreator;
        this.playedGameAdder = playedGameAdder;
        this.seasonSchedules = seasonSchedules;
        this.leagueRepository = leagueRepository;
        this.seasonRepository = seasonRepository;
        this.divisionRepository = divisionRepository;
        this.teamRepository = teamRepository;
        this.seasonGameRepository = seasonGameRepository;
        this.leagueTeamPlayerService = leagueTeamPlayerService;
        this.gameCommands = gameCommands;
        this.gameWriteGate = gameWriteGate;
        this.permissionContext = permissionContext;
        this.ownerArchiveGate = ownerArchiveGate;
        this.seasonGamesNews = seasonGamesNews;
    }

    @Override
    public Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal) {
        return scheduledGameCreator.create(request, principal);
    }

    @Override
    public Game addPlayedGame(LogLeagueGameRequest request, PlaygroundPrincipal principal) {
        try {
            return playedGameAdder.add(request, principal);
        } catch (DataIntegrityViolationException e) {
            if (!UniqueIndexes.isViolated(RECORD_REQUEST_INDEX, e)) {
                throw e;
            }
            return playedGameAdder.add(request, principal);
        }
    }

    @Override
    @Transactional
    public Season publishSchedule(PublishScheduleRequest request, PlaygroundPrincipal principal) {
        Long seasonId = request.seasonId();
        SeasonInLeague locked = lockFor(PlaygroundResourceAction.PUBLISH_SCHEDULE, seasonId, principal);
        requireInSeason(request.divisionId(), seasonId);
        if (!scheduleOf(seasonId).canBePublished(locked.league(), request.divisionId())) {
            throw new WrongStateException();
        }

        Map<Long, LineUp> lineUps = lineUpsOf(requireTeams(request));
        List<Long> gameIds = gameCommands.scheduleGames(new GamesToSchedule(
                seasonId,
                principal.id(),
                locked.league().getGameDefaults(),
                locked.league().getTimezone(),
                request.place(),
                request.games().stream()
                        .map(game -> new GameToSchedule(
                                game.localStart(),
                                game.court(),
                                lineUps.get(game.homeTeamId()),
                                lineUps.get(game.awayTeamId())))
                        .toList()));
        seasonGamesNews.published(seasonId, gameIds, principal.id());
        log.info("Season {} got a schedule of {} game(s)", seasonId, gameIds.size());
        return locked.season();
    }

    @Override
    @Transactional
    public Season takeBackSchedule(Long seasonId, Long divisionId, PlaygroundPrincipal principal) {
        SeasonInLeague locked = lockFor(PlaygroundResourceAction.TAKE_BACK_SCHEDULE, seasonId, principal);
        requireInSeason(divisionId, seasonId);
        if (!scheduleOf(seasonId).canBeTakenBack(divisionId)) {
            throw new WrongStateException();
        }

        List<LockedGame> games = gameCommands.lockOpenToTheRoster(
                seasonGameRepository.findIdsOfGamesAhead(seasonId, divisionId, Instant.now()));
        List<Long> plannedIds = games.stream()
                .map(LockedGame::game)
                .filter(game -> game.getGameStatus() == GameStatus.SCHEDULED)
                .map(Game::getId)
                .toList();
        if (plannedIds.isEmpty()) {
            throw new WrongStateException();
        }
        seasonGamesNews.willBeTakenBack(seasonId, plannedIds, principal.id());
        gameCommands.deleteGames(games);
        log.info("Season {} had {} game(s) taken back", seasonId, games.size());
        return locked.season();
    }

    @Override
    @Transactional
    public Season cancelGames(List<Long> gameIds, String reason, PlaygroundPrincipal principal) {
        Counts.requireOneTo(MAX_GAMES_TO_CANCEL, gameIds.size());
        GamesOfASeason locked = lockGames(gameIds, principal);
        Long seasonId = locked.season().getId();
        List<Game> cancelled = gameCommands.cancel(locked.games(), reason);
        seasonGamesNews.cancelled(seasonId, cancelled, principal.id());
        log.info("Season {} had {} game(s) cancelled", seasonId, cancelled.size());
        return locked.season();
    }

    @Override
    @Transactional
    public Season moveGames(List<Long> gameIds, LocalDate toDate, PlaygroundPrincipal principal) {
        Counts.requireOneTo(MAX_GAMES_TO_MOVE, gameIds.size());
        GamesOfASeason locked = lockGames(gameIds, principal);
        if (locked.games().stream().map(game -> dayOf(game.game())).distinct().count() > 1) {
            throw new WrongStateException();
        }
        Long seasonId = locked.season().getId();
        GamesMoved moved = gameCommands.moveToDay(locked.games(), principal.id(), toDate);
        seasonGamesNews.moved(seasonId, moved, toDate, principal.id());
        log.info(
                "Season {} had {} game(s) moved to another day, and {} on again on their own",
                seasonId,
                moved.toAnotherDay().size(),
                moved.onAgain().size());
        return locked.season();
    }

    private static LocalDate dayOf(Game game) {
        return TimeZones.clockTimeOf(game.getStartDate(), game.getTimeZone()).toLocalDate();
    }

    private record GamesOfASeason(Season season, List<LockedGame> games) {}

    private GamesOfASeason lockGames(List<Long> gameIds, PlaygroundPrincipal principal) {
        Set<Long> ids = Set.copyOf(gameIds);
        List<Long> seasonIds = seasonGameRepository.findSeasonIdsOfGames(ids);
        if (seasonIds.size() != 1 || seasonIds.getFirst() == null) {
            throw new WrongStateException();
        }
        Season season = lockFor(PlaygroundResourceAction.UPDATE, seasonIds.getFirst(), principal)
                .season();
        List<LockedGame> games = gameWriteGate.lockForWrite(ids);
        if (games.size() < ids.size()) {
            throw new WrongStateException();
        }
        return new GamesOfASeason(season, games);
    }

    private SeasonInLeague lockFor(PlaygroundResourceAction action, Long seasonId, PlaygroundPrincipal principal) {
        Long leagueId =
                seasonRepository.findLeagueIdById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));
        boolean leagueArchived = ownerArchiveGate.lockArchived(leagueId);
        seasonRepository.lockAgainstNewGames(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));

        Season season = seasonRepository.findById(seasonId).orElseThrow();
        League league = leagueRepository.findById(leagueId).orElseThrow();
        permissionContext.assertOwnerAdmin(
                principal,
                LeaguePermissionContext.seasonResource(seasonId, league),
                OwnerType.LEAGUE,
                leagueId,
                action);
        if (leagueArchived) {
            throw new LeagueArchivedException(leagueId);
        }
        return new SeasonInLeague(season, league);
    }

    private SeasonSchedule scheduleOf(Long seasonId) {
        return seasonSchedules.findBySeasonIds(Set.of(seasonId)).get(seasonId);
    }

    private void requireInSeason(Long divisionId, Long seasonId) {
        if (divisionId != null && !divisionRepository.existsByIdAndSeasonId(divisionId, seasonId)) {
            throw new ResourceNotFoundException("Division", "id", divisionId);
        }
    }

    private Set<Long> requireTeams(PublishScheduleRequest request) {
        if (request.games().stream().anyMatch(game -> game.homeTeamId().equals(game.awayTeamId()))) {
            throw new InputNotAcceptedException();
        }
        Set<Long> teamIds = request.games().stream()
                .flatMap(game -> Stream.of(game.homeTeamId(), game.awayTeamId()))
                .collect(Collectors.toSet());
        long playable = teamRepository.findAllById(teamIds).stream()
                .filter(team -> isToPlay(team, request))
                .count();
        if (playable < teamIds.size()) {
            throw new WrongStateException();
        }
        return teamIds;
    }

    private Map<Long, LineUp> lineUpsOf(Set<Long> teamIds) {
        Map<Long, List<LeagueTeamPlayer>> players = leagueTeamPlayerService.findPlayers(teamIds);
        return teamIds.stream()
                .collect(Collectors.toMap(
                        teamId -> teamId,
                        teamId -> new LineUp(
                                teamId,
                                players.getOrDefault(teamId, List.of()).stream()
                                        .map(LeagueTeamPlayer::getPerson)
                                        .toList())));
    }

    private static boolean isToPlay(LeagueTeam team, PublishScheduleRequest request) {
        return team.getArchivedAt() == null
                && team.getSeasonId().equals(request.seasonId())
                && Objects.equals(team.getDivisionId(), request.divisionId());
    }
}
