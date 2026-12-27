package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.GameScoreResult.NotEntered;
import com.wilton.playground.core.domain.score.GameScoreResult.Tie;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.domain.score.PointsScore;
import com.wilton.playground.core.domain.score.SetPoints;
import com.wilton.playground.core.domain.score.SetsScore;
import com.wilton.playground.core.domain.score.SideScore;
import com.wilton.playground.core.domain.score.TennisScore;
import com.wilton.playground.core.domain.score.TennisSet;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.core.service.dto.SideScoreEntry;
import com.wilton.playground.core.service.dto.SideScoreRequest;
import com.wilton.playground.core.service.dto.SideScoreRequest.Points;
import com.wilton.playground.core.service.dto.SideScoreRequest.Sets;
import com.wilton.playground.core.service.dto.SideScoreRequest.Tennis;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class GameScoreServiceIntegrationTest extends AbstractIntegrationTest {

    private record Sides(Game game, ParticipationType type, Long first, Long second) {}

    @Autowired
    private GameScoreService gameScoreService;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private TeamInstanceRepository teamInstanceRepository;

    @Autowired
    private IndividualParticipantRepository individualParticipantRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
    }

    @ParameterizedTest
    @MethodSource("eachKind")
    void eachKind_teams_isStoredAndReadBack(
            SportType sport, SideScoreRequest first, SideScoreRequest second, int firstTotal, int secondTotal) {
        assertStoredAndReadBack(twoTeams(sport), first, second, firstTotal, secondTotal);
    }

    static Stream<Arguments> eachKind() {
        return Stream.concat(
                Stream.of(Arguments.of(SportType.BASKETBALL, new Points(88), new Points(91), 88, 91)),
                eachKindForPlayers());
    }

    @ParameterizedTest
    @MethodSource("eachKindForPlayers")
    void eachKind_players_isStoredAndReadBack(
            SportType sport, SideScoreRequest first, SideScoreRequest second, int firstTotal, int secondTotal) {
        assertStoredAndReadBack(twoPlayers(sport), first, second, firstTotal, secondTotal);
    }

    static Stream<Arguments> eachKindForPlayers() {
        return Stream.of(
                Arguments.of(SportType.PICKLEBALL, sets(11, 9, 12), sets(7, 11, 10), 2, 1),
                Arguments.of(
                        SportType.TENNIS,
                        new Tennis(List.of(new TennisSet(7, 7), new TennisSet(3, null), new TennisSet(6, null))),
                        new Tennis(List.of(new TennisSet(6, 5), new TennisSet(6, null), new TennisSet(2, null))),
                        2,
                        1));
    }

    @Test
    void zeroToZero_isEntered_andNoRow_isNot() {
        Sides entered = twoTeams(SportType.BASKETBALL);
        Sides notEntered = twoTeams(SportType.BASKETBALL);

        save(entered, new Points(0), new Points(0));

        assertThat(scoresOf(entered)).containsOnlyKeys(entered.first(), entered.second());
        assertThat(resultOf(entered)).isEqualTo(new Tie());
        assertThat(scoresOf(notEntered)).isEmpty();
        assertThat(resultOf(notEntered)).isEqualTo(new NotEntered());
    }

    @ParameterizedTest
    @EnumSource(ParticipationType.class)
    void fewerSetsThanBefore_leavesNoOldSet(ParticipationType type) {
        Sides sides = twoSides(SportType.PICKLEBALL, type);
        save(sides, sets(11, 9, 12), sets(7, 11, 10));

        save(sides, sets(11, 11), sets(5, 6));

        assertThat(setsOf(sides, sides.first())).containsExactly(new SetPoints(11), new SetPoints(11));
        assertThat(setsOf(sides, sides.second())).containsExactly(new SetPoints(5), new SetPoints(6));
        assertThat(rows("sets_score")).isEqualTo(2);
        assertThat(rows("sets_score_set")).isEqualTo(4);
    }

    @Test
    void setsThatShrinkAndGrowInOneTransaction_areTheLastOnes() {
        Sides sides = twoTeams(SportType.VOLLEYBALL);
        save(sides, sets(25, 20, 15), sets(20, 25, 10));

        transaction.executeWithoutResult(_ -> {
            save(sides, sets(25), sets(23));
            save(sides, sets(21, 25, 25, 15), sets(25, 22, 27, 9));
        });

        assertThat(setsOf(sides, sides.first()))
                .containsExactly(new SetPoints(21), new SetPoints(25), new SetPoints(25), new SetPoints(15));
        assertThat(rows("sets_score_set")).isEqualTo(8);
    }

    @Test
    void anEvenSet_countsForNobody() {
        Sides sides = twoTeams(SportType.TENNIS);

        save(
                sides,
                new Tennis(List.of(new TennisSet(6, null), new TennisSet(3, null))),
                new Tennis(List.of(new TennisSet(4, null), new TennisSet(3, null))));

        assertThat(totalOf(sides, sides.first())).isEqualTo(1);
        assertThat(totalOf(sides, sides.second())).isZero();
    }

    @Test
    void totalsWithoutAStoredScore_areStoredWithoutSets() {
        Sides sides = twoTeams(SportType.VOLLEYBALL);

        saveTotals(sides, 2, 1);

        assertThat(totalOf(sides, sides.first())).isEqualTo(2);
        assertThat(totalOf(sides, sides.second())).isEqualTo(1);
        assertThat(rows("sets_score_set")).isZero();
    }

    @Test
    void sameTotals_keepTheSets() {
        Sides sides = twoTeams(SportType.VOLLEYBALL);
        save(sides, sets(25, 20, 15), sets(20, 25, 10));

        saveTotals(sides, 2, 1);

        assertThat(setsOf(sides, sides.first()))
                .containsExactly(new SetPoints(25), new SetPoints(20), new SetPoints(15));
        assertThat(setsOf(sides, sides.second()))
                .containsExactly(new SetPoints(20), new SetPoints(25), new SetPoints(10));
    }

    @Test
    void oneTotalDiffers_emptiesTheSetsOfBothSides() {
        Sides sides = twoTeams(SportType.VOLLEYBALL);
        save(sides, sets(25, 20, 15), sets(20, 25, 10));

        saveTotals(sides, 3, 1);

        assertThat(totalOf(sides, sides.first())).isEqualTo(3);
        assertThat(totalOf(sides, sides.second())).isEqualTo(1);
        assertThat(rows("sets_score_set")).isZero();
    }

    @ParameterizedTest
    @EnumSource(ParticipationType.class)
    void aSideThatIsDeleted_takesItsScoreAndSets_andTheResultIsNotEntered(ParticipationType type) {
        Sides sides = twoSides(SportType.PICKLEBALL, type);
        save(sides, sets(11, 9, 12), sets(7, 11, 10));
        JpaRepository<?, Long> sideRepository =
                switch (type) {
                    case TEAM -> teamInstanceRepository;
                    case INDIVIDUAL -> individualParticipantRepository;
                };

        transaction.executeWithoutResult(_ -> {
            assertThat(sideRepository.findById(sides.first())).isPresent();
            assertThat(scoresOf(sides)).hasSize(2);
            sideRepository.deleteById(sides.first());
        });

        assertThat(scoresOf(sides)).containsOnlyKeys(sides.second());
        assertThat(rows("sets_score")).isEqualTo(1);
        assertThat(rows("sets_score_set")).isEqualTo(3);
        assertThat(resultOf(sides)).isEqualTo(new NotEntered());
    }

    @Test
    void aMissingScore_doesNotLose() {
        Sides sides = twoTeams(SportType.BASKETBALL);
        jdbc.update("INSERT INTO points_score (team_instance_id, points) VALUES (?, 3)", sides.first());

        assertThat(resultOf(sides)).isEqualTo(new NotEntered());
    }

    @Test
    void severalGames_haveEachTheirOwnResult() {
        Sides teams = twoTeams(SportType.BASKETBALL);
        Sides players = twoPlayers(SportType.TENNIS);
        Game withoutSides = saveGame(SportType.VOLLEYBALL);
        save(teams, new Points(3), new Points(2));
        save(players, new Tennis(List.of(new TennisSet(4, null))), new Tennis(List.of(new TennisSet(6, null))));

        assertThat(gameScoreService.resultsOf(
                        List.of(teams.game().getId(), players.game().getId(), withoutSides.getId())))
                .isEqualTo(Map.of(
                        teams.game().getId(),
                        new Winner(teams.first()),
                        players.game().getId(),
                        new Winner(players.second()),
                        withoutSides.getId(),
                        new NotEntered()));
    }

    @Test
    void threeTeams_haveNoResult() {
        Sides sides = twoTeams(SportType.BASKETBALL);
        save(sides, new Points(3), new Points(2));
        jdbc.update("INSERT INTO points_score (team_instance_id, points) VALUES (?, 1)", saveTeam(sides.game()));

        assertThat(resultOf(sides)).isEqualTo(new NotEntered());
    }

    private void assertStoredAndReadBack(
            Sides sides, SideScoreRequest first, SideScoreRequest second, int firstTotal, int secondTotal) {
        save(sides, first, second);

        Map<Long, SideScore> scores = scoresOf(sides);
        assertThat(scores).containsOnlyKeys(sides.first(), sides.second());
        assertThat(scores.get(sides.first()).total()).isEqualTo(firstTotal);
        assertThat(scores.get(sides.second()).total()).isEqualTo(secondTotal);
        assertHolds(scores.get(sides.first()), first);
        assertHolds(scores.get(sides.second()), second);
        assertThat(resultOf(sides)).isEqualTo(new Winner(firstTotal > secondTotal ? sides.first() : sides.second()));
    }

    private static void assertHolds(SideScore score, SideScoreRequest request) {
        switch (request) {
            case Points(int points) -> {
                assertThat(score).isInstanceOf(PointsScore.class);
                assertThat(score.total()).isEqualTo(points);
            }
            case Sets(List<SetPoints> sets) ->
                assertThat(((SetsScore) score).getSets()).isEqualTo(sets);
            case Tennis(List<TennisSet> sets) ->
                assertThat(((TennisScore) score).getSets()).isEqualTo(sets);
        }
    }

    private void save(Sides sides, SideScoreRequest first, SideScoreRequest second) {
        gameScoreService.saveLogged(
                sides.game().getSportType(),
                sides.type(),
                List.of(new SideScoreEntry(sides.first(), first), new SideScoreEntry(sides.second(), second)));
    }

    private void saveTotals(Sides sides, int first, int second) {
        gameScoreService.saveTotals(sides.game(), Map.of(sides.first(), first, sides.second(), second));
    }

    private Map<Long, SideScore> scoresOf(Sides sides) {
        return gameScoreService.scoresOf(
                sides.game().getSportType().scoreKind(), sides.type(), List.of(sides.first(), sides.second()));
    }

    private int totalOf(Sides sides, Long sideId) {
        return scoresOf(sides).get(sideId).total();
    }

    private List<SetPoints> setsOf(Sides sides, Long sideId) {
        return ((SetsScore) scoresOf(sides).get(sideId)).getSets();
    }

    private GameScoreResult resultOf(Sides sides) {
        Long gameId = sides.game().getId();
        return gameScoreService.resultsOf(List.of(gameId)).get(gameId);
    }

    private int rows(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private Sides twoSides(SportType sport, ParticipationType type) {
        return switch (type) {
            case TEAM -> twoTeams(sport);
            case INDIVIDUAL -> twoPlayers(sport);
        };
    }

    private Sides twoTeams(SportType sport) {
        Game game = saveGame(sport);
        return new Sides(game, ParticipationType.TEAM, saveTeam(game), saveTeam(game));
    }

    private Sides twoPlayers(SportType sport) {
        Game game = saveGame(sport);
        return new Sides(
                game, ParticipationType.INDIVIDUAL, savePlayer(game, "score-first"), savePlayer(game, "score-second"));
    }

    private Game saveGame(SportType sport) {
        Game game = new Game();
        game.setSportType(sport);
        game.setStartDate(Instant.parse("2026-04-01T18:00:00Z"));
        game.setTimeZone("UTC");
        return gameRepository.save(game);
    }

    private Long saveTeam(Game game) {
        TeamInstance team = new TeamInstance();
        team.setGame(game);
        team.setSideNumber(teamInstanceRepository.nextSideNumber(game.getId()));
        return teamInstanceRepository.save(team).getId();
    }

    private Long savePlayer(Game game, String username) {
        IndividualParticipant player = new IndividualParticipant();
        player.setGame(game);
        player.setSideNumber(individualParticipantRepository.nextSideNumber(game.getId()));
        player.setUserId(getCurrentUserId(authenticatedTester(username)));
        return individualParticipantRepository.save(player).getId();
    }

    private static Sets sets(int... points) {
        return new Sets(Arrays.stream(points).mapToObj(SetPoints::new).toList());
    }
}
