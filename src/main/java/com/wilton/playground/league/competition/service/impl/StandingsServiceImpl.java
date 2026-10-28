package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.service.GameOutcomeService;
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
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StandingsServiceImpl implements StandingsService {

    private static final Logger log = LoggerFactory.getLogger(StandingsServiceImpl.class);

    private static final String FORFEITED = "FORFEITED";
    private static final String FORFEIT_WITHOUT_RESULT = "FORFEIT_WITHOUT_RESULT";
    private static final String CONFIRMED_TIE = "CONFIRMED_TIE";

    private static final Comparator<StandingRow> DISPLAY_ORDER = Comparator.comparing(
                    StandingRow::winPct, Comparator.nullsLast(Comparator.<Double>reverseOrder()))
            .thenComparing(StandingRow::wins, Comparator.reverseOrder())
            .thenComparingInt(StandingRow::losses)
            .thenComparing(StandingRow::teamName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(StandingRow::teamId);

    private final GameResultRepository gameResultRepository;
    private final GameOutcomeService gameOutcomeService;
    private final LeagueTeamRepository leagueTeamRepository;

    @Autowired
    public StandingsServiceImpl(
            GameResultRepository gameResultRepository,
            GameOutcomeService gameOutcomeService,
            LeagueTeamRepository leagueTeamRepository) {
        this.gameResultRepository = gameResultRepository;
        this.gameOutcomeService = gameOutcomeService;
        this.leagueTeamRepository = leagueTeamRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<StandingRow> standingsForSeason(Long seasonId) {
        List<StandingsRawRow> rawRows = gameResultRepository.findStandingsRawRows(seasonId);

        // Group rows by gameId — each game has two team_instance rows.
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

        // Batch-resolve winners for all non-forfeit games from their current scores.
        Map<Long, Optional<Long>> winnersByGameId =
                nonForfeitGameIds.isEmpty() ? Map.of() : gameOutcomeService.getGameWinners(nonForfeitGameIds);

        // Aggregate W/L per LeagueTeam.id (sourceTeamId on the team_instance row).
        Map<Long, TeamStats> statsByTeamId = new HashMap<>();
        for (Map.Entry<Long, List<StandingsRawRow>> entry : rowsByGameId.entrySet()) {
            Long gameId = entry.getKey();
            List<StandingsRawRow> gameRows = entry.getValue();
            if (gameRows.size() != 2) {
                // Defensive: a properly-scheduled game has exactly two team_instance rows.
                continue;
            }

            boolean forfeited = FORFEITED.equals(gameRows.get(0).getGameStatus());
            Long winnerTeamInstanceId = forfeited
                    ? gameRows.get(0).getForfeitWinnerTeamInstanceId()
                    : winnersByGameId.getOrDefault(gameId, Optional.empty()).orElse(null);
            if (winnerTeamInstanceId == null) {
                log.warn(
                        "standings_game_excluded seasonId={} gameId={} reason={}",
                        seasonId,
                        gameId,
                        forfeited ? FORFEIT_WITHOUT_RESULT : CONFIRMED_TIE);
                continue;
            }

            for (StandingsRawRow row : gameRows) {
                Long sourceTeamId = row.getSourceTeamId();
                if (sourceTeamId == null) {
                    continue; // team_instance not linked to a LeagueTeam — skip from standings
                }
                TeamStats stats = statsByTeamId.computeIfAbsent(sourceTeamId, _ -> new TeamStats());
                if (row.getTeamInstanceId().equals(winnerTeamInstanceId)) {
                    stats.wins++;
                } else {
                    stats.losses++;
                }
            }
        }

        // Every non-archived team is listed; archived teams only when they have a counting game.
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
            int played = stats.wins + stats.losses;
            Double winPct = played == 0 ? null : (double) stats.wins / played;
            unranked.add(new StandingRow(team.getId(), team.getName(), 0, stats.wins, stats.losses, played, winPct));
        }
        return rank(unranked);
    }

    /**
     * Sorts into display order and assigns the standard competition rank (1,2,2,4). Teams share a
     * rank iff (winPct, wins, losses) are equal; name and id only order rows within a shared rank.
     */
    static List<StandingRow> rank(List<StandingRow> unranked) {
        List<StandingRow> sorted = unranked.stream().sorted(DISPLAY_ORDER).toList();
        List<StandingRow> ranked = new ArrayList<>(sorted.size());
        for (int i = 0; i < sorted.size(); i++) {
            StandingRow row = sorted.get(i);
            StandingRow previous = i == 0 ? null : ranked.get(i - 1);
            int rank = previous != null && sharesRank(previous, row) ? previous.rank() : i + 1;
            ranked.add(new StandingRow(
                    row.teamId(), row.teamName(), rank, row.wins(), row.losses(), row.gamesPlayed(), row.winPct()));
        }
        return ranked;
    }

    private static boolean sharesRank(StandingRow a, StandingRow b) {
        return Objects.equals(a.winPct(), b.winPct()) && a.wins() == b.wins() && a.losses() == b.losses();
    }

    private static final class TeamStats {
        int wins;
        int losses;
    }
}
