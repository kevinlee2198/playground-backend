package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.shared.ScoreKind;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.GameScoreResult.NotEntered;
import com.wilton.playground.core.domain.score.GameScoreResult.Tie;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.league.competition.domain.Division;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.DivisionRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonGameRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.repository.StandingsRawRow;
import com.wilton.playground.league.competition.service.StandingsService;
import com.wilton.playground.league.competition.service.dto.SeasonTable;
import com.wilton.playground.league.competition.service.impl.TableOrder.GameOfTeam;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class StandingsServiceImpl implements StandingsService {

    private static final Logger log = LoggerFactory.getLogger(StandingsServiceImpl.class);

    private final SeasonRepository seasonRepository;
    private final SeasonGameRepository seasonGameRepository;
    private final GameScoreService gameScoreService;
    private final LeagueTeamRepository leagueTeamRepository;
    private final DivisionRepository divisionRepository;

    @Autowired
    StandingsServiceImpl(
            SeasonRepository seasonRepository,
            SeasonGameRepository seasonGameRepository,
            GameScoreService gameScoreService,
            LeagueTeamRepository leagueTeamRepository,
            DivisionRepository divisionRepository) {
        this.seasonRepository = seasonRepository;
        this.seasonGameRepository = seasonGameRepository;
        this.gameScoreService = gameScoreService;
        this.leagueTeamRepository = leagueTeamRepository;
        this.divisionRepository = divisionRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<SeasonTable> tablesOfSeason(Long seasonId) {
        SportType sport =
                seasonRepository.findSportTypeById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));
        List<GameOfTeam> games = countingGames(seasonId, sport.scoreKind());

        Map<Long, List<LeagueTeam>> teamsByDivisionId = new HashMap<>();
        for (LeagueTeam team : teamsInTheTables(seasonId, games)) {
            teamsByDivisionId
                    .computeIfAbsent(team.getDivisionId(), _ -> new ArrayList<>())
                    .add(team);
        }
        List<Division> divisions = divisionRepository.findBySeasonIdInOrderByCreatedDateAscIdAsc(Set.of(seasonId));

        List<SeasonTable> tables = new ArrayList<>();
        for (Division division : divisions) {
            List<LeagueTeam> teams = teamsByDivisionId.getOrDefault(division.getId(), List.of());
            tables.add(new SeasonTable(division, TableOrder.rank(sport, teams, games)));
        }
        List<LeagueTeam> teamsInNone = teamsByDivisionId.getOrDefault(null, List.of());
        if (divisions.isEmpty() || !teamsInNone.isEmpty()) {
            tables.add(new SeasonTable(null, TableOrder.rank(sport, teamsInNone, games)));
        }
        return tables;
    }

    private List<GameOfTeam> countingGames(Long seasonId, ScoreKind scoreKind) {
        List<StandingsRawRow> rows = seasonGameRepository.findStandingsRawRows(seasonId);
        Map<Long, Integer> totals = new HashMap<>();
        gameScoreService
                .scoresOf(
                        scoreKind,
                        rows.stream()
                                .filter(row -> !row.getForfeit())
                                .map(StandingsRawRow::getSideId)
                                .toList())
                .forEach((sideId, score) -> totals.put(sideId, score.total()));

        List<GameOfTeam> games = new ArrayList<>();
        for (List<StandingsRawRow> sides : rows.stream()
                .collect(Collectors.groupingBy(StandingsRawRow::getGameId))
                .values()) {
            if (sides.size() != 2) {
                continue;
            }
            GameScoreResult result = resultOf(sides, totals);
            if (result instanceof NotEntered) {
                log.warn("standings_game_excluded reason=NO_SCORE");
                continue;
            }
            addForTeam(games, sides.getFirst(), sides.getLast(), result, totals);
            addForTeam(games, sides.getLast(), sides.getFirst(), result, totals);
        }
        return games;
    }

    private static GameScoreResult resultOf(List<StandingsRawRow> sides, Map<Long, Integer> totals) {
        StandingsRawRow first = sides.getFirst();
        return first.getForfeit()
                ? new Winner(first.getStatedWinnerSideId())
                : GameScoreResult.between(
                        sides.stream().map(StandingsRawRow::getSideId).toList(), totals);
    }

    private static void addForTeam(
            List<GameOfTeam> games,
            StandingsRawRow side,
            StandingsRawRow opponent,
            GameScoreResult result,
            Map<Long, Integer> totals) {
        if (side.getLeagueTeamId() == null) {
            return;
        }
        boolean tied = result instanceof Tie;
        boolean won = result.equals(new Winner(side.getSideId()));
        TeamRecord record = new TeamRecord(
                won ? 1 : 0,
                won || tied ? 0 : 1,
                tied ? 1 : 0,
                totals.getOrDefault(side.getSideId(), 0),
                totals.getOrDefault(opponent.getSideId(), 0));
        games.add(new GameOfTeam(side.getLeagueTeamId(), opponent.getLeagueTeamId(), record));
    }

    private Collection<LeagueTeam> teamsInTheTables(Long seasonId, List<GameOfTeam> games) {
        List<LeagueTeam> teams = new ArrayList<>(leagueTeamRepository.findBySeasonIdAndArchivedAtIsNull(seasonId));
        Set<Long> archivedIds = games.stream().map(GameOfTeam::teamId).collect(Collectors.toSet());
        teams.forEach(team -> archivedIds.remove(team.getId()));
        if (!archivedIds.isEmpty()) {
            teams.addAll(leagueTeamRepository.findByIdIn(archivedIds));
        }
        return teams;
    }
}
