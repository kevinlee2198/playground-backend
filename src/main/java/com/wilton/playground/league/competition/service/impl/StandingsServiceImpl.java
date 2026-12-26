package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.GameScoreResult.NotEntered;
import com.wilton.playground.core.domain.score.GameScoreResult.Tie;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.StandingsRawRow;
import com.wilton.playground.league.competition.service.StandingsService;
import com.wilton.playground.league.competition.service.dto.StandingRow;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class StandingsServiceImpl implements StandingsService {

    private static final Logger log = LoggerFactory.getLogger(StandingsServiceImpl.class);

    private static final String FORFEITED = "FORFEITED";
    private static final String FORFEIT_WITHOUT_RESULT = "FORFEIT_WITHOUT_RESULT";
    private static final String NO_SCORE = "NO_SCORE";

    private static final Comparator<StandingRow> DISPLAY_ORDER = Comparator.comparing(
                    StandingRow::winPct, Comparator.nullsLast(Comparator.<Double>reverseOrder()))
            .thenComparing(StandingRow::wins, Comparator.reverseOrder())
            .thenComparingInt(StandingRow::losses)
            .thenComparing(StandingRow::teamName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(StandingRow::teamId);

    private final GameResultRepository gameResultRepository;
    private final GameScoreService gameScoreService;
    private final LeagueTeamRepository leagueTeamRepository;

    @Autowired
    StandingsServiceImpl(
            GameResultRepository gameResultRepository,
            GameScoreService gameScoreService,
            LeagueTeamRepository leagueTeamRepository) {
        this.gameResultRepository = gameResultRepository;
        this.gameScoreService = gameScoreService;
        this.leagueTeamRepository = leagueTeamRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<StandingRow> standingsForSeason(Long seasonId) {
        List<StandingsRawRow> rawRows = gameResultRepository.findStandingsRawRows(seasonId);

        Map<Long, List<StandingsRawRow>> rowsByGameId = new HashMap<>();
        Set<Long> nonForfeitGameIds = new HashSet<>();
        for (StandingsRawRow row : rawRows) {
            rowsByGameId
                    .computeIfAbsent(row.getGameId(), _ -> new ArrayList<>())
                    .add(row);
            if (!FORFEITED.equals(row.getGameStatus())) {
                nonForfeitGameIds.add(row.getGameId());
            }
        }

        Map<Long, GameScoreResult> resultsByGameId =
                nonForfeitGameIds.isEmpty() ? Map.of() : gameScoreService.resultsOf(nonForfeitGameIds);

        Map<Long, TeamStats> statsByTeamId = new HashMap<>();
        for (Map.Entry<Long, List<StandingsRawRow>> entry : rowsByGameId.entrySet()) {
            Long gameId = entry.getKey();
            List<StandingsRawRow> gameRows = entry.getValue();
            if (gameRows.size() != 2) {
                continue;
            }

            boolean forfeited = FORFEITED.equals(gameRows.get(0).getGameStatus());
            GameScoreResult result = forfeited
                    ? forfeitResult(gameRows.get(0).getForfeitWinnerTeamInstanceId())
                    : resultsByGameId.getOrDefault(gameId, new NotEntered());
            if (result instanceof NotEntered) {
                log.warn("standings_game_excluded reason={}", forfeited ? FORFEIT_WITHOUT_RESULT : NO_SCORE);
                continue;
            }

            for (StandingsRawRow row : gameRows) {
                Long sourceTeamId = row.getSourceTeamId();
                if (sourceTeamId == null) {
                    continue;
                }
                TeamStats stats = statsByTeamId.computeIfAbsent(sourceTeamId, _ -> new TeamStats());
                if (result instanceof Tie) {
                    stats.ties++;
                } else if (result.equals(new Winner(row.getTeamInstanceId()))) {
                    stats.wins++;
                } else {
                    stats.losses++;
                }
            }
        }

        Map<Long, LeagueTeam> teamsById = new HashMap<>();
        for (LeagueTeam team : leagueTeamRepository.findBySeasonIdAndArchivedAtIsNull(seasonId)) {
            teamsById.put(team.getId(), team);
        }
        Set<Long> missingTeamIds = new HashSet<>(statsByTeamId.keySet());
        missingTeamIds.removeAll(teamsById.keySet());
        if (!missingTeamIds.isEmpty()) {
            for (LeagueTeam team : leagueTeamRepository.findByIdIn(missingTeamIds)) {
                teamsById.put(team.getId(), team);
            }
        }

        List<StandingRow> unranked = new ArrayList<>(teamsById.size());
        for (LeagueTeam team : teamsById.values()) {
            TeamStats stats = statsByTeamId.getOrDefault(team.getId(), new TeamStats());
            int played = stats.wins + stats.losses + stats.ties;
            Double winPct = played == 0 ? null : (stats.wins + stats.ties / 2.0) / played;
            unranked.add(new StandingRow(
                    team.getId(), team.getName(), 0, stats.wins, stats.losses, stats.ties, played, winPct));
        }
        return rank(unranked);
    }

    private static GameScoreResult forfeitResult(Long winnerTeamInstanceId) {
        return winnerTeamInstanceId == null ? new NotEntered() : new Winner(winnerTeamInstanceId);
    }

    static List<StandingRow> rank(List<StandingRow> unranked) {
        List<StandingRow> sorted = unranked.stream().sorted(DISPLAY_ORDER).toList();
        List<StandingRow> ranked = new ArrayList<>(sorted.size());
        for (int i = 0; i < sorted.size(); i++) {
            StandingRow row = sorted.get(i);
            StandingRow previous = i == 0 ? null : ranked.get(i - 1);
            int rank = previous != null && sharesRank(previous, row) ? previous.rank() : i + 1;
            ranked.add(new StandingRow(
                    row.teamId(),
                    row.teamName(),
                    rank,
                    row.wins(),
                    row.losses(),
                    row.ties(),
                    row.gamesPlayed(),
                    row.winPct()));
        }
        return ranked;
    }

    private static boolean sharesRank(StandingRow a, StandingRow b) {
        return Objects.equals(a.winPct(), b.winPct()) && a.wins() == b.wins() && a.losses() == b.losses();
    }

    private static final class TeamStats {
        int wins;
        int losses;
        int ties;
    }
}
