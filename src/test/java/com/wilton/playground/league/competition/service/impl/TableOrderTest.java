package com.wilton.playground.league.competition.service.impl;

import static com.wilton.playground.common.shared.SportType.BASKETBALL;
import static com.wilton.playground.common.shared.SportType.SOCCER;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.service.dto.StandingRow;
import com.wilton.playground.league.competition.service.impl.TableOrder.GameOfTeam;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class TableOrderTest {

    private static final LeagueTeam REDS = team(1L, "Reds");
    private static final LeagueTeam BLUES = team(2L, "Blues");
    private static final LeagueTeam GREENS = team(3L, "Greens");
    private static final LeagueTeam GOLDS = team(4L, "Golds");
    private static final LeagueTeam OF_ANOTHER_TABLE = team(5L, "Whites");

    private final List<GameOfTeam> games = new ArrayList<>();

    @Nested
    class PointsOrPercentage {

        @Test
        void inSoccer_threeWinsAndThreeLosses_standAboveOneWinAndFourTies() {
            for (int i = 0; i < 3; i++) {
                game(REDS, 1, OF_ANOTHER_TABLE, 0);
                game(REDS, 0, OF_ANOTHER_TABLE, 1);
            }
            game(BLUES, 9, OF_ANOTHER_TABLE, 0);
            for (int i = 0; i < 4; i++) {
                game(BLUES, 1, OF_ANOTHER_TABLE, 1);
            }
            game(BLUES, 0, OF_ANOTHER_TABLE, 1);

            List<StandingRow> rows = TableOrder.rank(SOCCER, List.of(BLUES, REDS), games);

            assertThat(told(rows)).containsExactly("1 Reds", "2 Blues");
            assertThat(rows).extracting(StandingRow::points).containsExactly(9, 7);
        }

        @Test
        void inAnotherSport_theShareOfWinsDecides_andThereAreNoPoints() {
            game(REDS, 1, OF_ANOTHER_TABLE, 0);
            game(BLUES, 9, OF_ANOTHER_TABLE, 0);
            game(BLUES, 9, OF_ANOTHER_TABLE, 0);
            game(BLUES, 1, OF_ANOTHER_TABLE, 1);

            List<StandingRow> rows = TableOrder.rank(BASKETBALL, List.of(BLUES, REDS), games);

            assertThat(told(rows)).containsExactly("1 Reds", "2 Blues");
            assertThat(rows).extracting(StandingRow::points).containsOnlyNulls();
        }

        @Test
        void aTeamWithoutAGame_standsLastByPercentage_andHasNoPointsInSoccer() {
            game(REDS, 0, OF_ANOTHER_TABLE, 2);

            assertThat(told(TableOrder.rank(BASKETBALL, List.of(BLUES, REDS), games)))
                    .containsExactly("1 Reds", "2 Blues");

            List<StandingRow> soccer = TableOrder.rank(SOCCER, List.of(BLUES, REDS), games);
            assertThat(told(soccer)).containsExactly("1 Blues SCORE_DIFFERENCE", "2 Reds");
            assertThat(soccer).extracting(StandingRow::points).containsExactly(0, 0);
        }
    }

    @Nested
    class EqualTeams {

        @Test
        void two_areOrderedByTheirOwnGame_beforeTheDifference() {
            game(REDS, 1, BLUES, 0);
            game(REDS, 0, OF_ANOTHER_TABLE, 20);
            game(BLUES, 20, OF_ANOTHER_TABLE, 0);

            assertThat(order(BASKETBALL, BLUES, REDS)).containsExactly("1 Reds HEAD_TO_HEAD", "2 Blues");
            assertThat(order(SOCCER, BLUES, REDS)).containsExactly("1 Reds HEAD_TO_HEAD", "2 Blues");
        }

        @Test
        void threeInACircle_goOnToTheDifference() {
            game(REDS, 1, BLUES, 0);
            game(BLUES, 5, GREENS, 0);
            game(GREENS, 2, REDS, 0);

            assertThat(order(BASKETBALL, GREENS, BLUES, REDS))
                    .containsExactly("1 Blues SCORE_DIFFERENCE", "2 Reds SCORE_DIFFERENCE", "3 Greens");
        }

        @Test
        void three_ofWhomNotAllHaveMet_areNotComparedByTheirOwnGames() {
            game(REDS, 1, BLUES, 0);
            game(REDS, 0, OF_ANOTHER_TABLE, 5);
            game(BLUES, 4, OF_ANOTHER_TABLE, 0);
            game(GREENS, 1, OF_ANOTHER_TABLE, 0);
            game(GREENS, 0, OF_ANOTHER_TABLE, 1);

            assertThat(order(BASKETBALL, REDS, BLUES, GREENS))
                    .containsExactly("1 Blues SCORE_DIFFERENCE", "2 Greens SCORE_DIFFERENCE", "3 Reds");
        }

        @Test
        void three_whoMetUnequallyOften_areNotComparedByTheirOwnGames() {
            game(REDS, 1, BLUES, 0);
            game(REDS, 1, BLUES, 0);
            game(BLUES, 1, GREENS, 0);
            game(GREENS, 1, REDS, 0);
            game(REDS, 0, OF_ANOTHER_TABLE, 9);
            game(BLUES, 9, OF_ANOTHER_TABLE, 0);

            assertThat(order(BASKETBALL, REDS, BLUES, GREENS))
                    .containsExactly("1 Blues SCORE_DIFFERENCE", "2 Greens SCORE_DIFFERENCE", "3 Reds");
        }

        @Test
        void onceOneIsSeparated_theOtherTwoStartAgainWithTheirOwnGame() {
            game(REDS, 1, BLUES, 0);
            game(BLUES, 2, GREENS, 0);
            game(GREENS, 3, REDS, 0);
            game(GREENS, 0, OF_ANOTHER_TABLE, 0);
            game(BLUES, 0, OF_ANOTHER_TABLE, 0);
            game(REDS, 0, OF_ANOTHER_TABLE, 0);

            assertThat(order(BASKETBALL, REDS, GREENS, BLUES))
                    .containsExactly("1 Blues HEAD_TO_HEAD", "2 Greens SCORE_DIFFERENCE", "3 Reds");
        }

        @Test
        void two_whoTiedTheirOwnGame_goOnToTheDifference() {
            game(REDS, 1, BLUES, 1);
            game(REDS, 1, OF_ANOTHER_TABLE, 0);
            game(BLUES, 4, OF_ANOTHER_TABLE, 0);

            assertThat(order(SOCCER, REDS, BLUES)).containsExactly("1 Blues SCORE_DIFFERENCE", "2 Reds");
        }

        @Test
        void aForfeitBetweenThem_isAGameBetweenThem() {
            forfeitedTo(REDS, BLUES);
            game(REDS, 0, OF_ANOTHER_TABLE, 20);
            game(BLUES, 20, OF_ANOTHER_TABLE, 0);

            assertThat(order(BASKETBALL, BLUES, REDS)).containsExactly("1 Reds HEAD_TO_HEAD", "2 Blues");
        }

        @Test
        void four_ofWhomTwoPairsMet_arePartedByTheDifference_andEachPairByItsOwnGame() {
            game(BLUES, 3, REDS, 0);
            game(GOLDS, 1, GREENS, 0);
            game(REDS, 5, OF_ANOTHER_TABLE, 0);
            game(BLUES, 0, OF_ANOTHER_TABLE, 1);
            game(GREENS, 1, OF_ANOTHER_TABLE, 0);
            game(GOLDS, 0, OF_ANOTHER_TABLE, 1);

            assertThat(order(BASKETBALL, REDS, BLUES, GREENS, GOLDS))
                    .containsExactly(
                            "1 Blues HEAD_TO_HEAD", "2 Reds SCORE_DIFFERENCE", "3 Golds HEAD_TO_HEAD", "4 Greens");
        }

        @Test
        void whoNothingSeparates_shareARank_andStandByName() {
            game(REDS, 3, OF_ANOTHER_TABLE, 0);
            game(BLUES, 3, OF_ANOTHER_TABLE, 0);
            game(GREENS, 1, OF_ANOTHER_TABLE, 0);

            assertThat(order(BASKETBALL, REDS, GREENS, BLUES))
                    .containsExactly("1 Blues", "1 Reds SCORE_DIFFERENCE", "3 Greens");
        }

        @Test
        void ofOneRank_standByNameInAnyCase_thenInTheOrderTheyWereMade() {
            List<LeagueTeam> teams = List.of(team(2L, "Bravo"), team(9L, "alpha"), team(3L, "Alpha"));

            assertThat(TableOrder.rank(BASKETBALL, teams, games))
                    .extracting(StandingRow::teamId)
                    .containsExactly(3L, 9L, 2L);
        }
    }

    private void game(LeagueTeam home, int homeScore, LeagueTeam away, int awayScore) {
        games.add(ofTeam(home, homeScore, away, awayScore));
        games.add(ofTeam(away, awayScore, home, homeScore));
    }

    private void forfeitedTo(LeagueTeam winner, LeagueTeam loser) {
        games.add(new GameOfTeam(winner.getId(), loser.getId(), new TeamRecord(1, 0, 0, 0, 0)));
        games.add(new GameOfTeam(loser.getId(), winner.getId(), new TeamRecord(0, 1, 0, 0, 0)));
    }

    private static GameOfTeam ofTeam(LeagueTeam team, int scoreFor, LeagueTeam opponent, int scoreAgainst) {
        return new GameOfTeam(
                team.getId(),
                opponent.getId(),
                new TeamRecord(
                        scoreFor > scoreAgainst ? 1 : 0,
                        scoreFor < scoreAgainst ? 1 : 0,
                        scoreFor == scoreAgainst ? 1 : 0,
                        scoreFor,
                        scoreAgainst));
    }

    private List<String> order(SportType sport, LeagueTeam... teams) {
        return told(TableOrder.rank(sport, List.of(teams), games));
    }

    private static List<String> told(List<StandingRow> rows) {
        List<LeagueTeam> teams = List.of(REDS, BLUES, GREENS, GOLDS);
        return rows.stream()
                .map(row -> row.rank() + " "
                        + teams.get(row.teamId().intValue() - 1).getName()
                        + (row.aheadBy() == null ? "" : " " + row.aheadBy()))
                .toList();
    }

    private static LeagueTeam team(Long id, String name) {
        LeagueTeam team = new LeagueTeam();
        team.setId(id);
        team.setName(name);
        return team;
    }
}
