package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.ScoreKind;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.score.PointsScore;
import com.wilton.playground.core.domain.score.SideScore;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.DivisionRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonGameRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.repository.StandingsRawRow;
import com.wilton.playground.league.competition.service.dto.SeasonTable;
import com.wilton.playground.league.competition.service.dto.StandingRow;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class StandingsServiceImplTest {

    private static final Long SEASON_ID = 1L;
    private static final Long REDS = 1000L;
    private static final Long BLUES = 2000L;
    private static final Long ARCHIVED = 3000L;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private SeasonGameRepository seasonGameRepository;

    @Mock
    private GameScoreService gameScoreService;

    @Mock
    private LeagueTeamRepository leagueTeamRepository;

    @Mock
    private DivisionRepository divisionRepository;

    private final List<StandingsRawRow> sides = new ArrayList<>();
    private final Map<Long, SideScore> scores = new HashMap<>();

    private StandingsServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new StandingsServiceImpl(
                seasonRepository, seasonGameRepository, gameScoreService, leagueTeamRepository, divisionRepository);
        when(seasonRepository.findSportTypeById(SEASON_ID)).thenReturn(Optional.of(SportType.BASKETBALL));
        when(seasonGameRepository.findStandingsRawRows(SEASON_ID)).thenReturn(sides);
        when(gameScoreService.scoresOf(any(ScoreKind.class), anyCollection())).thenReturn(scores);
    }

    @Test
    void beforeTheFirstGame_everyTeamStandsThereWithZeros() {
        activeTeams(team(REDS, "Reds"), team(BLUES, "Blues"));

        assertThat(rows())
                .containsExactly(
                        new StandingRow(BLUES, 1, 0, 0, 0, 0, null, null, 0, 0, null),
                        new StandingRow(REDS, 1, 0, 0, 0, 0, null, null, 0, 0, null));
        verify(leagueTeamRepository, never()).findByIdIn(anyCollection());
    }

    @Test
    void confirmedScores_giveWinsTiesAndTotals() {
        activeTeams(team(REDS, "Reds"), team(BLUES, "Blues"));
        played(1L, REDS, 72, BLUES, 65);
        played(2L, BLUES, 50, REDS, 50);

        assertThat(rows())
                .containsExactly(
                        new StandingRow(REDS, 1, 1, 0, 1, 2, 0.75, null, 122, 115, null),
                        new StandingRow(BLUES, 2, 0, 1, 1, 2, 0.25, null, 115, 122, null));
    }

    @Test
    void aForfeit_isAWinAndALoss_andAddsNothingToTheTotals() {
        activeTeams(team(REDS, "Reds"), team(BLUES, "Blues"));
        forfeited(1L, REDS, BLUES, 10L);

        assertThat(rows())
                .containsExactly(
                        new StandingRow(REDS, 1, 1, 0, 0, 1, 1.0, null, 0, 0, null),
                        new StandingRow(BLUES, 2, 0, 1, 0, 1, 0.0, null, 0, 0, null));
        verify(gameScoreService).scoresOf(ScoreKind.POINTS, List.of());
    }

    @Test
    void aForfeitOfBothTeams_isALossForEach() {
        activeTeams(team(REDS, "Reds"), team(BLUES, "Blues"));
        forfeited(1L, REDS, BLUES, null);

        assertThat(rows())
                .containsExactly(
                        new StandingRow(BLUES, 1, 0, 1, 0, 1, 0.0, null, 0, 0, null),
                        new StandingRow(REDS, 1, 0, 1, 0, 1, 0.0, null, 0, 0, null));
    }

    @Test
    void aGameWithoutAScoreOnBothSides_isLeftOut() {
        activeTeams(team(REDS, "Reds"), team(BLUES, "Blues"));
        played(1L, REDS, 3, BLUES, 1);
        scores.remove(11L);

        assertThat(rows()).extracting(StandingRow::gamesPlayed).containsExactly(0, 0);
    }

    @Test
    void anArchivedTeam_standsThereOnlyWithAGameThatCounts() {
        activeTeams(team(REDS, "Reds"));
        when(leagueTeamRepository.findByIdIn(Set.of(ARCHIVED))).thenReturn(List.of(team(ARCHIVED, "Archived")));
        assertThat(rows()).extracting(StandingRow::teamId).containsExactly(REDS);

        played(1L, REDS, 1, ARCHIVED, 2);

        assertThat(rows()).extracting(StandingRow::teamId).containsExactly(ARCHIVED, REDS);
    }

    @Test
    void aSideWithoutATeam_hasNoRow_andItsOpponentKeepsTheGame() {
        activeTeams(team(BLUES, "Blues"));
        played(1L, null, 1, BLUES, 2);

        assertThat(rows()).containsExactly(new StandingRow(BLUES, 1, 1, 0, 0, 1, 1.0, null, 2, 1, null));
    }

    @Test
    void aGameWithOneSide_isLeftOut() {
        activeTeams(team(REDS, "Reds"));
        forfeited(1L, REDS, BLUES, 10L);
        sides.removeLast();

        assertThat(rows()).extracting(StandingRow::gamesPlayed).containsExactly(0);
    }

    private List<StandingRow> rows() {
        List<SeasonTable> tables = service.tablesOfSeason(SEASON_ID);
        assertThat(tables).hasSize(1);
        return tables.getFirst().rows();
    }

    private void activeTeams(LeagueTeam... teams) {
        when(leagueTeamRepository.findBySeasonIdAndArchivedAtIsNull(SEASON_ID)).thenReturn(Arrays.asList(teams));
    }

    private void played(Long gameId, Long homeTeamId, int home, Long awayTeamId, int away) {
        sides(gameId, false, homeTeamId, awayTeamId, null);
        scores.put(gameId * 10, points(home));
        scores.put(gameId * 10 + 1, points(away));
    }

    private void forfeited(Long gameId, Long homeTeamId, Long awayTeamId, Long winnerSideId) {
        sides(gameId, true, homeTeamId, awayTeamId, winnerSideId);
    }

    private void sides(Long gameId, boolean forfeit, Long homeTeamId, Long awayTeamId, Long winnerSideId) {
        sides.add(side(gameId, forfeit, gameId * 10, homeTeamId, winnerSideId));
        sides.add(side(gameId, forfeit, gameId * 10 + 1, awayTeamId, winnerSideId));
    }

    private static StandingsRawRow side(
            Long gameId, boolean forfeit, Long sideId, Long leagueTeamId, Long winnerSideId) {
        StandingsRawRow side = mock(StandingsRawRow.class);
        when(side.getGameId()).thenReturn(gameId);
        when(side.getForfeit()).thenReturn(forfeit);
        when(side.getSideId()).thenReturn(sideId);
        when(side.getLeagueTeamId()).thenReturn(leagueTeamId);
        when(side.getStatedWinnerSideId()).thenReturn(winnerSideId);
        return side;
    }

    private static SideScore points(int total) {
        PointsScore score = (PointsScore) SideScore.of(ScoreKind.POINTS, null);
        score.setPoints(total);
        return score;
    }

    private static LeagueTeam team(Long id, String name) {
        LeagueTeam team = new LeagueTeam();
        team.setId(id);
        team.setName(name);
        return team;
    }
}
