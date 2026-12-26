package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.score.GameScoreResult.NotEntered;
import com.wilton.playground.core.domain.score.GameScoreResult.Tie;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.StandingsRawRow;
import com.wilton.playground.league.competition.service.dto.StandingRow;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class StandingsServiceImplTest {

    private static final Long SEASON_ID = 1L;

    private static final Long GAME_1 = 10L;
    private static final Long GAME_2 = 20L;
    private static final Long GAME_3 = 30L;

    private static final Long TI_A = 100L;
    private static final Long TI_B = 200L;
    private static final Long TI_C = 300L;
    private static final Long TI_D = 400L;
    private static final Long TI_E = 500L;
    private static final Long TI_F = 600L;

    private static final Long TEAM_A = 1000L;
    private static final Long TEAM_B = 2000L;
    private static final Long TEAM_C = 3000L;
    private static final Long TEAM_D = 4000L;

    @Mock
    private GameResultRepository gameResultRepository;

    @Mock
    private GameScoreService gameScoreService;

    @Mock
    private LeagueTeamRepository leagueTeamRepository;

    private StandingsServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new StandingsServiceImpl(gameResultRepository, gameScoreService, leagueTeamRepository);
    }

    private StandingsRawRow row(Long gameId, String gameStatus, Long tiId, Long sourceTeamId, Long forfeitWinnerId) {
        StandingsRawRow row = mock(StandingsRawRow.class);
        when(row.getGameId()).thenReturn(gameId);
        when(row.getGameStatus()).thenReturn(gameStatus);
        when(row.getTeamInstanceId()).thenReturn(tiId);
        when(row.getSourceTeamId()).thenReturn(sourceTeamId);
        when(row.getForfeitWinnerTeamInstanceId()).thenReturn(forfeitWinnerId);
        return row;
    }

    private LeagueTeam team(Long id, String name) {
        LeagueTeam team = new LeagueTeam();
        team.setId(id);
        team.setName(name);
        return team;
    }

    private void seedActiveTeams(LeagueTeam... teams) {
        when(leagueTeamRepository.findBySeasonIdAndArchivedAtIsNull(SEASON_ID)).thenReturn(List.of(teams));
    }

    private static StandingRow unranked(Long teamId, String name, int wins, int losses) {
        return unranked(teamId, name, wins, losses, 0);
    }

    private static StandingRow unranked(Long teamId, String name, int wins, int losses, int ties) {
        int played = wins + losses + ties;
        return new StandingRow(
                teamId, name, 0, wins, losses, ties, played, played == 0 ? null : (wins + ties / 2.0) / played);
    }

    private static StandingRow byTeam(List<StandingRow> rows, Long teamId) {
        return rows.stream().filter(r -> r.teamId().equals(teamId)).findFirst().orElseThrow();
    }

    @Nested
    class StandingsForSeason {

        @Test
        void noRawRows_returnsSeededZeroRows() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"));
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of());

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).hasSize(2);
            assertThat(result).allSatisfy(r -> {
                assertThat(r.gamesPlayed()).isZero();
                assertThat(r.winPct()).isNull();
                assertThat(r.rank()).isEqualTo(1);
            });
        }

        @Test
        void zeroGameTeams_present_withNullWinPct() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"), team(TEAM_C, "Greens"));
            StandingsRawRow rowA = row(GAME_1, "COMPLETE", TI_A, TEAM_A, null);
            StandingsRawRow rowB = row(GAME_1, "COMPLETE", TI_B, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));
            when(gameScoreService.resultsOf(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, new Winner(TI_A)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).extracting(StandingRow::teamId).containsExactly(TEAM_A, TEAM_B, TEAM_C);
            StandingRow idle = byTeam(result, TEAM_C);
            assertThat(idle.gamesPlayed()).isZero();
            assertThat(idle.winPct()).isNull();
            assertThat(idle.rank()).isEqualTo(3);
            assertThat(byTeam(result, TEAM_B).winPct()).isEqualTo(0.0);
        }

        @Test
        void forfeitGame_winnerTeamGetsWin_loserGetsLoss() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"));
            StandingsRawRow rowA = row(GAME_1, "FORFEITED", TI_A, TEAM_A, TI_A);
            StandingsRawRow rowB = row(GAME_1, "FORFEITED", TI_B, TEAM_B, TI_A);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            verify(gameScoreService, never()).resultsOf(anyCollection());
            assertThat(result).hasSize(2);
            StandingRow winnerRow = byTeam(result, TEAM_A);
            StandingRow loserRow = byTeam(result, TEAM_B);
            assertThat(winnerRow.wins()).isEqualTo(1);
            assertThat(winnerRow.losses()).isEqualTo(0);
            assertThat(loserRow.wins()).isEqualTo(0);
            assertThat(loserRow.losses()).isEqualTo(1);
        }

        @Test
        void confirmedScoreGame_countsTheWinnerOfItsScore() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"));
            StandingsRawRow rowA = row(GAME_1, "FINALIZED", TI_A, TEAM_A, null);
            StandingsRawRow rowB = row(GAME_1, "FINALIZED", TI_B, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));
            when(gameScoreService.resultsOf(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, new Winner(TI_A)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(byTeam(result, TEAM_A).wins()).isEqualTo(1);
            assertThat(byTeam(result, TEAM_A).losses()).isEqualTo(0);
            assertThat(byTeam(result, TEAM_B).wins()).isEqualTo(0);
            assertThat(byTeam(result, TEAM_B).losses()).isEqualTo(1);
        }

        @Test
        void aTie_countsForBothTeams_asHalfAWin() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"));
            StandingsRawRow rowA = row(GAME_1, "FINALIZED", TI_A, TEAM_A, null);
            StandingsRawRow rowB = row(GAME_1, "FINALIZED", TI_B, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));
            when(gameScoreService.resultsOf(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, new Tie()));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result)
                    .containsExactly(
                            new StandingRow(TEAM_B, "Blues", 1, 0, 0, 1, 1, 0.5),
                            new StandingRow(TEAM_A, "Reds", 1, 0, 0, 1, 1, 0.5));
        }

        @Test
        void winAndTie_isThreeQuarters() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"));
            StandingsRawRow rowA1 = row(GAME_1, "FINALIZED", TI_A, TEAM_A, null);
            StandingsRawRow rowB1 = row(GAME_1, "FINALIZED", TI_B, TEAM_B, null);
            StandingsRawRow rowA2 = row(GAME_2, "FINALIZED", TI_C, TEAM_A, null);
            StandingsRawRow rowB2 = row(GAME_2, "FINALIZED", TI_D, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA1, rowB1, rowA2, rowB2));
            when(gameScoreService.resultsOf(Set.of(GAME_1, GAME_2)))
                    .thenReturn(Map.of(GAME_1, new Winner(TI_A), GAME_2, new Tie()));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result)
                    .containsExactly(
                            new StandingRow(TEAM_A, "Reds", 1, 1, 0, 1, 2, 0.75),
                            new StandingRow(TEAM_B, "Blues", 2, 0, 1, 1, 2, 0.25));
        }

        @Test
        void confirmedWithoutAScore_excluded() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"));
            StandingsRawRow rowA = row(GAME_1, "FINALIZED", TI_A, TEAM_A, null);
            StandingsRawRow rowB = row(GAME_1, "FINALIZED", TI_B, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));
            when(gameScoreService.resultsOf(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, new NotEntered()));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).hasSize(2);
            assertThat(result).allSatisfy(r -> {
                assertThat(r.gamesPlayed()).isZero();
                assertThat(r.wins()).isZero();
                assertThat(r.losses()).isZero();
                assertThat(r.ties()).isZero();
                assertThat(r.winPct()).isNull();
            });
        }

        @Test
        void gameDeletedBeforeItsScoreIsRead_excluded() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"));
            StandingsRawRow rowA = row(GAME_1, "FINALIZED", TI_A, TEAM_A, null);
            StandingsRawRow rowB = row(GAME_1, "FINALIZED", TI_B, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));
            when(gameScoreService.resultsOf(Set.of(GAME_1))).thenReturn(Map.of());

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).extracting(StandingRow::gamesPlayed).containsExactly(0, 0);
        }

        @Test
        void forfeitWithoutResultRow_excluded_notDraw() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"));
            StandingsRawRow rowA = row(GAME_1, "FORFEITED", TI_A, TEAM_A, null);
            StandingsRawRow rowB = row(GAME_1, "FORFEITED", TI_B, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            verify(gameScoreService, never()).resultsOf(anyCollection());
            assertThat(result).hasSize(2);
            assertThat(result).allSatisfy(r -> assertThat(r.gamesPlayed()).isZero());
        }

        @Test
        void archivedTeamWithGames_present_archivedTeamWithoutGames_absent() {
            seedActiveTeams(team(TEAM_A, "Reds"));
            StandingsRawRow rowA = row(GAME_1, "FINALIZED", TI_A, TEAM_A, null);
            StandingsRawRow rowD = row(GAME_1, "FINALIZED", TI_D, TEAM_D, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowD));
            when(gameScoreService.resultsOf(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, new Winner(TI_D)));
            when(leagueTeamRepository.findByIdIn(Set.of(TEAM_D))).thenReturn(List.of(team(TEAM_D, "Archived")));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).extracting(StandingRow::teamId).containsExactly(TEAM_D, TEAM_A);
            assertThat(byTeam(result, TEAM_D).wins()).isEqualTo(1);
            assertThat(byTeam(result, TEAM_A).losses()).isEqualTo(1);
        }

        @Test
        void noArchivedTeamsPlayed_doesNotLoadExtraTeams() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"));
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of());

            service.standingsForSeason(SEASON_ID);

            verify(leagueTeamRepository, never()).findByIdIn(anyCollection());
        }

        @Test
        void mixedForfeitedAndConfirmed_standingsReflectBoth() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"));
            StandingsRawRow rowA1 = row(GAME_1, "FORFEITED", TI_A, TEAM_A, TI_A);
            StandingsRawRow rowB1 = row(GAME_1, "FORFEITED", TI_B, TEAM_B, TI_A);
            StandingsRawRow rowA2 = row(GAME_2, "FINALIZED", TI_C, TEAM_A, null);
            StandingsRawRow rowB2 = row(GAME_2, "FINALIZED", TI_D, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA1, rowB1, rowA2, rowB2));
            when(gameScoreService.resultsOf(Set.of(GAME_2))).thenReturn(Map.of(GAME_2, new Winner(TI_D)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(byTeam(result, TEAM_A).wins()).isEqualTo(1);
            assertThat(byTeam(result, TEAM_A).losses()).isEqualTo(1);
            assertThat(byTeam(result, TEAM_B).wins()).isEqualTo(1);
            assertThat(byTeam(result, TEAM_B).losses()).isEqualTo(1);
        }

        @Test
        void skipsRowsWithoutSourceTeamId() {
            seedActiveTeams(team(TEAM_B, "Blues"));
            StandingsRawRow rowA = row(GAME_1, "FINALIZED", TI_A, null, null);
            StandingsRawRow rowB = row(GAME_1, "FINALIZED", TI_B, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));
            when(gameScoreService.resultsOf(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, new Winner(TI_B)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().teamId()).isEqualTo(TEAM_B);
            assertThat(result.getFirst().wins()).isEqualTo(1);
        }

        @Test
        void skipsGamesWithWrongRowCount() {
            seedActiveTeams(team(TEAM_A, "Reds"));
            StandingsRawRow rowA = row(GAME_1, "FINALIZED", TI_A, TEAM_A, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA));
            when(gameScoreService.resultsOf(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, new Winner(TI_A)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().gamesPlayed()).isZero();
        }

        @Test
        void threeWayCycle_allShareRankOne() {
            seedActiveTeams(team(TEAM_A, "Reds"), team(TEAM_B, "Blues"), team(TEAM_C, "Greens"));
            StandingsRawRow g1a = row(GAME_1, "FINALIZED", TI_A, TEAM_A, null);
            StandingsRawRow g1b = row(GAME_1, "FINALIZED", TI_B, TEAM_B, null);
            StandingsRawRow g2a = row(GAME_2, "FINALIZED", TI_C, TEAM_B, null);
            StandingsRawRow g2b = row(GAME_2, "FINALIZED", TI_D, TEAM_C, null);
            StandingsRawRow g3a = row(GAME_3, "FINALIZED", TI_E, TEAM_C, null);
            StandingsRawRow g3b = row(GAME_3, "FINALIZED", TI_F, TEAM_A, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID))
                    .thenReturn(List.of(g1a, g1b, g2a, g2b, g3a, g3b));
            when(gameScoreService.resultsOf(Set.of(GAME_1, GAME_2, GAME_3)))
                    .thenReturn(Map.of(GAME_1, new Winner(TI_A), GAME_2, new Winner(TI_C), GAME_3, new Winner(TI_E)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).extracting(StandingRow::rank).containsExactly(1, 1, 1);
            assertThat(result).extracting(StandingRow::winPct).containsOnly(0.5);
            assertThat(result).extracting(StandingRow::teamName).containsExactly("Blues", "Greens", "Reds");
        }
    }

    @Nested
    class Rank {

        @Test
        void rank_sharesTiesAndSkips_1_2_2_4() {
            List<StandingRow> ranked = StandingsServiceImpl.rank(List.of(
                    unranked(4L, "D", 0, 3),
                    unranked(2L, "B", 2, 1),
                    unranked(1L, "A", 3, 0),
                    unranked(3L, "C", 2, 1)));

            assertThat(ranked).extracting(StandingRow::teamId).containsExactly(1L, 2L, 3L, 4L);
            assertThat(ranked).extracting(StandingRow::rank).containsExactly(1, 2, 2, 4);
        }

        @Test
        void rank_tieBreakDisplayOrder_nameCaseInsensitiveThenId() {
            List<StandingRow> ranked = StandingsServiceImpl.rank(
                    List.of(unranked(2L, "Bravo", 1, 1), unranked(9L, "alpha", 1, 1), unranked(3L, "alpha", 1, 1)));

            assertThat(ranked).extracting(StandingRow::teamId).containsExactly(3L, 9L, 2L);
            assertThat(ranked).extracting(StandingRow::rank).containsExactly(1, 1, 1);
        }

        @Test
        void rank_sameWinPctDifferentRecord_doesNotShareRank() {
            List<StandingRow> ranked =
                    StandingsServiceImpl.rank(List.of(unranked(1L, "A", 1, 1), unranked(2L, "B", 2, 2)));

            assertThat(ranked).extracting(StandingRow::teamId).containsExactly(2L, 1L);
            assertThat(ranked).extracting(StandingRow::rank).containsExactly(1, 2);
        }

        @Test
        void moreWins_comesFirst_atTheSamePercentage() {
            List<StandingRow> ranked =
                    StandingsServiceImpl.rank(List.of(unranked(1L, "A", 1, 1, 2), unranked(2L, "B", 2, 2)));

            assertThat(ranked).extracting(StandingRow::teamId).containsExactly(2L, 1L);
            assertThat(ranked).extracting(StandingRow::rank).containsExactly(1, 2);
        }

        @Test
        void fewerLosses_comesFirst_atTheSamePercentageAndWins() {
            List<StandingRow> ranked =
                    StandingsServiceImpl.rank(List.of(unranked(1L, "A", 0, 2, 2), unranked(2L, "B", 0, 1, 1)));

            assertThat(ranked).extracting(StandingRow::teamId).containsExactly(2L, 1L);
            assertThat(ranked).extracting(StandingRow::rank).containsExactly(1, 2);
        }

        @Test
        void tiesAlone_doNotBreakASharedRank() {
            List<StandingRow> ranked =
                    StandingsServiceImpl.rank(List.of(unranked(1L, "A", 1, 1), unranked(2L, "B", 1, 1, 5)));

            assertThat(ranked).extracting(StandingRow::rank).containsExactly(1, 1);
            assertThat(ranked).extracting(StandingRow::ties).containsExactly(0, 5);
        }

        @Test
        void rank_zeroGameTeams_sortLastAndShareRank() {
            List<StandingRow> ranked = StandingsServiceImpl.rank(
                    List.of(unranked(1L, "A", 0, 0), unranked(2L, "B", 0, 1), unranked(3L, "C", 0, 0)));

            assertThat(ranked).extracting(StandingRow::teamId).containsExactly(2L, 1L, 3L);
            assertThat(ranked).extracting(StandingRow::rank).containsExactly(1, 2, 2);
        }
    }
}
