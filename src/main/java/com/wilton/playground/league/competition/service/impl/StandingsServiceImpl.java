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
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StandingsServiceImpl implements StandingsService {

    private static final String FORFEITED = "FORFEITED";

    private final GameResultRepository gameResultRepository;
    private final LeagueTeamRepository teamRepository;
    private final GameOutcomeService gameOutcomeService;

    @Autowired
    public StandingsServiceImpl(
            GameResultRepository gameResultRepository,
            LeagueTeamRepository teamRepository,
            GameOutcomeService gameOutcomeService) {
        this.gameResultRepository = gameResultRepository;
        this.teamRepository = teamRepository;
        this.gameOutcomeService = gameOutcomeService;
    }

    @Override
    @Transactional(readOnly = true)
    public List<StandingRow> standingsForSeason(Long seasonId) {
        List<StandingsRawRow> rawRows = gameResultRepository.findStandingsRawRows(seasonId);
        if (rawRows.isEmpty()) {
            return List.of();
        }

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

        // Batch-resolve winners for all non-forfeit games.
        Map<Long, Optional<Long>> winnersByGameId = gameOutcomeService.getGameWinners(nonForfeitGameIds);

        // Aggregate W/L/D per LeagueTeam.id (sourceTeamId on the team_instance row).
        Map<Long, TeamStats> statsByTeamId = new HashMap<>();
        for (Map.Entry<Long, List<StandingsRawRow>> entry : rowsByGameId.entrySet()) {
            Long gameId = entry.getKey();
            List<StandingsRawRow> gameRows = entry.getValue();
            if (gameRows.size() != 2) {
                // Defensive: a properly-scheduled game has exactly two team_instance rows.
                continue;
            }

            Long winnerTeamInstanceId;
            if (FORFEITED.equals(gameRows.get(0).getGameStatus())) {
                winnerTeamInstanceId = gameRows.get(0).getForfeitWinnerTeamInstanceId();
            } else {
                winnerTeamInstanceId =
                        winnersByGameId.getOrDefault(gameId, Optional.empty()).orElse(null);
            }

            for (StandingsRawRow row : gameRows) {
                Long sourceTeamId = row.getSourceTeamId();
                if (sourceTeamId == null) {
                    continue; // team_instance not linked to a LeagueTeam — skip from standings
                }
                TeamStats stats = statsByTeamId.computeIfAbsent(sourceTeamId, _ -> new TeamStats());
                if (winnerTeamInstanceId == null) {
                    stats.draws++;
                } else if (row.getTeamInstanceId().equals(winnerTeamInstanceId)) {
                    stats.wins++;
                } else {
                    stats.losses++;
                }
            }
        }

        // Load team names in one round-trip.
        Map<Long, String> teamNamesById = new HashMap<>();
        for (LeagueTeam team : teamRepository.findAllById(statsByTeamId.keySet())) {
            teamNamesById.put(team.getId(), team.getName());
        }

        List<StandingRow> rows = new ArrayList<>(statsByTeamId.size());
        for (Map.Entry<Long, TeamStats> entry : statsByTeamId.entrySet()) {
            Long teamId = entry.getKey();
            TeamStats stats = entry.getValue();
            int played = stats.wins + stats.losses + stats.draws;
            double winPct = played == 0 ? 0.0 : (double) stats.wins / played;
            rows.add(new StandingRow(
                    teamId,
                    teamNamesById.getOrDefault(teamId, ""),
                    stats.wins,
                    stats.losses,
                    stats.draws,
                    played,
                    winPct));
        }

        rows.sort(Comparator.comparingDouble(StandingRow::winPct)
                .reversed()
                .thenComparing(StandingRow::teamName, Comparator.naturalOrder()));
        return rows;
    }

    private static final class TeamStats {
        int wins;
        int losses;
        int draws;
    }
}
