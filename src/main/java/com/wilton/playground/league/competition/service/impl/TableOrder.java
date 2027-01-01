package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.service.dto.AheadBy;
import com.wilton.playground.league.competition.service.dto.StandingRow;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class TableOrder {

    record GameOfTeam(Long teamId, Long opponentId, TeamRecord record) {}

    private static final Comparator<LeagueTeam> BY_NAME = Comparator.comparing(
                    LeagueTeam::getName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(LeagueTeam::getId);

    private final SportType sport;
    private final Map<Long, List<GameOfTeam>> gamesByTeamId;
    private final List<StandingRow> rows = new ArrayList<>();

    private TableOrder(SportType sport, Collection<GameOfTeam> games) {
        this.sport = sport;
        this.gamesByTeamId = games.stream().collect(Collectors.groupingBy(GameOfTeam::teamId));
    }

    static List<StandingRow> rank(SportType sport, Collection<LeagueTeam> teams, Collection<GameOfTeam> games) {
        TableOrder order = new TableOrder(sport, games);
        order.partedByPointsOrWinPct(teams).forEach(order::placeEqual);
        return order.rows;
    }

    private void placeEqual(List<LeagueTeam> equal) {
        List<List<LeagueTeam>> byTheirGames = partedByTheirGames(equal);
        List<List<LeagueTeam>> byDifference = partedByScoreDifference(equal);
        if (byTheirGames.size() > 1) {
            placeInTurn(byTheirGames, AheadBy.HEAD_TO_HEAD);
        } else if (byDifference.size() > 1) {
            placeInTurn(byDifference, AheadBy.SCORE_DIFFERENCE);
        } else {
            shareARank(equal);
        }
    }

    private List<List<LeagueTeam>> partedByPointsOrWinPct(Collection<LeagueTeam> teams) {
        return parted(teams, team -> pointsOrWinPct(recordOf(team)));
    }

    private List<List<LeagueTeam>> partedByTheirGames(List<LeagueTeam> equal) {
        if (!haveMetEquallyOften(equal)) {
            return List.of(equal);
        }
        return parted(equal, team -> pointsOrWinPct(sum(gamesAgainst(equal, team))));
    }

    private List<List<LeagueTeam>> partedByScoreDifference(List<LeagueTeam> equal) {
        return parted(equal, team -> (double) recordOf(team).scoreDifference());
    }

    private void placeInTurn(List<List<LeagueTeam>> parts, AheadBy reason) {
        for (List<LeagueTeam> part : parts) {
            placeEqual(part);
            if (part != parts.getLast()) {
                rows.add(rows.removeLast().withAheadBy(reason));
            }
        }
    }

    private void shareARank(List<LeagueTeam> equal) {
        int rank = rows.size() + 1;
        equal.stream().sorted(BY_NAME).forEach(team -> rows.add(row(team, rank)));
    }

    private static List<List<LeagueTeam>> parted(Collection<LeagueTeam> teams, Function<LeagueTeam, Double> value) {
        Map<Double, List<LeagueTeam>> parts = new TreeMap<>(Comparator.nullsLast(Comparator.reverseOrder()));
        for (LeagueTeam team : teams) {
            parts.computeIfAbsent(value.apply(team), _ -> new ArrayList<>()).add(team);
        }
        return List.copyOf(parts.values());
    }

    private Double pointsOrWinPct(TeamRecord record) {
        Integer points = sport.tablePoints(record.wins(), record.ties());
        if (points == null) {
            return record.winPct();
        }
        return points.doubleValue();
    }

    private boolean haveMetEquallyOften(List<LeagueTeam> teams) {
        return teams.stream()
                        .flatMap(team -> teams.stream()
                                .filter(other -> other != team)
                                .map(other -> gamesAgainst(List.of(other), team).count()))
                        .distinct()
                        .count()
                == 1;
    }

    private Stream<GameOfTeam> gamesAgainst(List<LeagueTeam> opponents, LeagueTeam team) {
        Set<Long> opponentIds = opponents.stream().map(LeagueTeam::getId).collect(Collectors.toSet());
        return gamesOf(team).filter(game -> opponentIds.contains(game.opponentId()));
    }

    private Stream<GameOfTeam> gamesOf(LeagueTeam team) {
        return gamesByTeamId.getOrDefault(team.getId(), List.of()).stream();
    }

    private TeamRecord recordOf(LeagueTeam team) {
        return sum(gamesOf(team));
    }

    private static TeamRecord sum(Stream<GameOfTeam> games) {
        return games.map(GameOfTeam::record).reduce(TeamRecord.NONE, TeamRecord::plus);
    }

    private StandingRow row(LeagueTeam team, int rank) {
        TeamRecord record = recordOf(team);
        return new StandingRow(
                team.getId(),
                rank,
                record.wins(),
                record.losses(),
                record.ties(),
                record.gamesPlayed(),
                record.winPct(),
                sport.tablePoints(record.wins(), record.ties()),
                record.scoreFor(),
                record.scoreAgainst(),
                null);
    }
}
