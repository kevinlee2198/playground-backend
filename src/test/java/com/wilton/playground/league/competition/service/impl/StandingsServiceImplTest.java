package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.StandingsRawRow;
import com.wilton.playground.league.competition.service.dto.StandingRow;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    @Mock
    private GameResultRepository gameResultRepository;

    @Mock
    private GameOutcomeService gameOutcomeService;

    private StandingsServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new StandingsServiceImpl(gameResultRepository, gameOutcomeService);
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

    @Nested
    class StandingsForSeason {

        @Test
        void emptyRawRows_returnsEmptyList() {
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of());

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).isEmpty();
            verifyNoInteractions(gameOutcomeService);
        }

        @Test
        void forfeitGame_winnerTeamGetsWin_loserGetsLoss() {
            // TI_A's team is the forfeit winner
            StandingsRawRow rowA = row(GAME_1, "FORFEITED", TI_A, TEAM_A, TI_A);
            StandingsRawRow rowB = row(GAME_1, "FORFEITED", TI_B, TEAM_B, TI_A);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));
            when(gameOutcomeService.getGameWinners(Set.of())).thenReturn(Map.of());

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).hasSize(2);
            StandingRow winnerRow = result.stream()
                    .filter(r -> r.teamId().equals(TEAM_A))
                    .findFirst()
                    .orElseThrow();
            StandingRow loserRow = result.stream()
                    .filter(r -> r.teamId().equals(TEAM_B))
                    .findFirst()
                    .orElseThrow();
            assertThat(winnerRow.wins()).isEqualTo(1);
            assertThat(winnerRow.losses()).isEqualTo(0);
            assertThat(loserRow.wins()).isEqualTo(0);
            assertThat(loserRow.losses()).isEqualTo(1);
        }

        @Test
        void confirmedScoreGame_usesGameOutcomeService() {
            StandingsRawRow rowA = row(GAME_1, "COMPLETE", TI_A, TEAM_A, null);
            StandingsRawRow rowB = row(GAME_1, "COMPLETE", TI_B, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));
            when(gameOutcomeService.getGameWinners(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, Optional.of(TI_A)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).hasSize(2);
            StandingRow winnerRow = result.stream()
                    .filter(r -> r.teamId().equals(TEAM_A))
                    .findFirst()
                    .orElseThrow();
            StandingRow loserRow = result.stream()
                    .filter(r -> r.teamId().equals(TEAM_B))
                    .findFirst()
                    .orElseThrow();
            assertThat(winnerRow.wins()).isEqualTo(1);
            assertThat(winnerRow.losses()).isEqualTo(0);
            assertThat(loserRow.wins()).isEqualTo(0);
            assertThat(loserRow.losses()).isEqualTo(1);
        }

        @Test
        void noWinnerDerivable_countsAsDraws() {
            StandingsRawRow rowA = row(GAME_1, "COMPLETE", TI_A, TEAM_A, null);
            StandingsRawRow rowB = row(GAME_1, "COMPLETE", TI_B, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));
            when(gameOutcomeService.getGameWinners(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, Optional.empty()));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).hasSize(2);
            for (StandingRow row : result) {
                assertThat(row.draws()).isEqualTo(1);
                assertThat(row.wins()).isEqualTo(0);
                assertThat(row.losses()).isEqualTo(0);
            }
        }

        @Test
        void mixedForfeitedAndConfirmed_standingsReflectBoth() {
            // Game 1: forfeited, TI_A wins
            StandingsRawRow rowA1 = row(GAME_1, "FORFEITED", TI_A, TEAM_A, TI_A);
            StandingsRawRow rowB1 = row(GAME_1, "FORFEITED", TI_B, TEAM_B, TI_A);
            // Game 2: confirmed score, TI_B wins
            StandingsRawRow rowA2 = row(GAME_2, "COMPLETE", TI_C, TEAM_A, null);
            StandingsRawRow rowB2 = row(GAME_2, "COMPLETE", TI_D, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA1, rowB1, rowA2, rowB2));
            when(gameOutcomeService.getGameWinners(Set.of(GAME_2))).thenReturn(Map.of(GAME_2, Optional.of(TI_D)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).hasSize(2);
            StandingRow teamARow = result.stream()
                    .filter(r -> r.teamId().equals(TEAM_A))
                    .findFirst()
                    .orElseThrow();
            StandingRow teamBRow = result.stream()
                    .filter(r -> r.teamId().equals(TEAM_B))
                    .findFirst()
                    .orElseThrow();
            // Team A: 1 win (game1 forfeit), 1 loss (game2)
            assertThat(teamARow.wins()).isEqualTo(1);
            assertThat(teamARow.losses()).isEqualTo(1);
            // Team B: 1 loss (game1 forfeit), 1 win (game2)
            assertThat(teamBRow.wins()).isEqualTo(1);
            assertThat(teamBRow.losses()).isEqualTo(1);
        }

        @Test
        void skipsRowsWithoutSourceTeamId() {
            // rowA has no sourceTeamId — should be skipped without NPE
            StandingsRawRow rowA = row(GAME_1, "COMPLETE", TI_A, null, null);
            StandingsRawRow rowB = row(GAME_1, "COMPLETE", TI_B, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));
            when(gameOutcomeService.getGameWinners(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, Optional.of(TI_B)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            // Only TEAM_B should appear; TI_A's team skipped
            assertThat(result).hasSize(1);
            assertThat(result.getFirst().teamId()).isEqualTo(TEAM_B);
            assertThat(result.getFirst().wins()).isEqualTo(1);
        }

        @Test
        void skipsGamesWithWrongRowCount() {
            // Only one row for GAME_1 — defensive skip
            StandingsRawRow rowA = row(GAME_1, "COMPLETE", TI_A, TEAM_A, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA));
            when(gameOutcomeService.getGameWinners(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, Optional.of(TI_A)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).isEmpty();
        }

        @Test
        void sortsByWinPctDescThenTeamIdAsc() {
            // 3-team round-robin: each beats one other → all end up 1W/1L = 0.5 winPct.
            // Tie-break must be teamId ASC: TEAM_A (1000) < TEAM_B (2000) < TEAM_C (3000).
            // Game 1: TEAM_A (TI_A) beats TEAM_B (TI_B)
            StandingsRawRow g1a = row(GAME_1, "COMPLETE", TI_A, TEAM_A, null);
            StandingsRawRow g1b = row(GAME_1, "COMPLETE", TI_B, TEAM_B, null);
            // Game 2: TEAM_B (TI_C) beats TEAM_C (TI_D)
            StandingsRawRow g2a = row(GAME_2, "COMPLETE", TI_C, TEAM_B, null);
            StandingsRawRow g2b = row(GAME_2, "COMPLETE", TI_D, TEAM_C, null);
            // Game 3: TEAM_C (TI_E) beats TEAM_A (TI_F)
            StandingsRawRow g3a = row(GAME_3, "COMPLETE", TI_E, TEAM_C, null);
            StandingsRawRow g3b = row(GAME_3, "COMPLETE", TI_F, TEAM_A, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID))
                    .thenReturn(List.of(g1a, g1b, g2a, g2b, g3a, g3b));
            when(gameOutcomeService.getGameWinners(Set.of(GAME_1, GAME_2, GAME_3)))
                    .thenReturn(
                            Map.of(GAME_1, Optional.of(TI_A), GAME_2, Optional.of(TI_C), GAME_3, Optional.of(TI_E)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            assertThat(result).hasSize(3);
            // All have winPct 0.5 — tie-break is teamId ASC
            assertThat(result.get(0).teamId()).isEqualTo(TEAM_A);
            assertThat(result.get(0).winPct()).isEqualTo(0.5);
            assertThat(result.get(1).teamId()).isEqualTo(TEAM_B);
            assertThat(result.get(1).winPct()).isEqualTo(0.5);
            assertThat(result.get(2).teamId()).isEqualTo(TEAM_C);
            assertThat(result.get(2).winPct()).isEqualTo(0.5);
        }

        @Test
        void winPctZeroForNoGames() {
            // This is not directly achievable since standingsForSeason only processes games that
            // come from the raw rows. A team with 0 games would never appear in raw rows.
            // Instead, test the 0-played case via equal scores (both get draws=1, played=1).
            // To produce winPct=0.0 we need wins=0, played>0 — e.g. all losses.
            StandingsRawRow rowA = row(GAME_1, "COMPLETE", TI_A, TEAM_A, null);
            StandingsRawRow rowB = row(GAME_1, "COMPLETE", TI_B, TEAM_B, null);
            when(gameResultRepository.findStandingsRawRows(SEASON_ID)).thenReturn(List.of(rowA, rowB));
            // TI_B wins → TEAM_A has 0 wins, 1 loss → winPct = 0.0
            when(gameOutcomeService.getGameWinners(Set.of(GAME_1))).thenReturn(Map.of(GAME_1, Optional.of(TI_B)));

            List<StandingRow> result = service.standingsForSeason(SEASON_ID);

            StandingRow loser = result.stream()
                    .filter(r -> r.teamId().equals(TEAM_A))
                    .findFirst()
                    .orElseThrow();
            assertThat(loser.winPct()).isEqualTo(0.0);
            assertThat(loser.gamesPlayed()).isEqualTo(1);
            assertThat(loser.wins()).isEqualTo(0);
        }
    }
}
