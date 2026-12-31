package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.jdbc.core.JdbcTemplate;

class RosterTestFixtures {

    static final String SIDES = "game_side";
    static final Long NO_PLACE = 999_999_999L;
    private static final String NAMED_SIDE = "SELECT s.id, s.game_id, s.side_number, coalesce(s.name, t.name) AS name"
            + " FROM game_side s LEFT JOIN league_team t ON t.id = s.league_team_id";

    private final JdbcTemplate jdbc;

    @Autowired
    RosterTestFixtures(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void saveAccount(Long id, String keycloakSub, String username, String firstName, String lastName) {
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale)"
                        + " VALUES (?, ?, ?, ?, ?, 'en')",
                id,
                keycloakSub,
                username,
                firstName,
                lastName);
        jdbc.update("INSERT INTO person (user_id) VALUES (?)", id);
    }

    List<Long> sidesOf(Long gameId) {
        return jdbc.queryForList("SELECT id FROM game_side WHERE game_id = ? ORDER BY side_number", Long.class, gameId);
    }

    List<Long> placesOn(Long sideId) {
        return jdbc.queryForList("SELECT id FROM game_athlete WHERE side_id = ? ORDER BY id", Long.class, sideId);
    }

    List<Map<String, Object>> statsIn(String table, Object gameId) {
        return jdbc.queryForList("""
                SELECT p.user_id, s.* FROM %s s
                JOIN game_athlete gp ON gp.id = s.athlete_id JOIN person p ON p.id = gp.person_id
                WHERE gp.game_id = ? ORDER BY p.user_id
                """.formatted(table), idOf(gameId));
    }

    long countStats(String table, Object gameId, Long userId) {
        return statsIn(table, gameId).stream()
                .filter(row -> userId.equals(row.get("user_id")))
                .count();
    }

    void enterAssists(Long athleteId, int assists) {
        jdbc.update("INSERT INTO basketball_stats (athlete_id, assists) VALUES (?, ?)", athleteId, assists);
    }

    void addSide(Long gameId, int sideNumber, String name) {
        jdbc.update("INSERT INTO game_side (game_id, side_number, name) VALUES (?, ?, ?)", gameId, sideNumber, name);
    }

    List<String> teamNamesOf(Long gameId) {
        return jdbc.queryForList(
                "SELECT name FROM (%s) WHERE game_id = ? ORDER BY side_number".formatted(NAMED_SIDE),
                String.class,
                gameId);
    }

    void putOnFirstSinglesSide(Long userId, Long gameId) {
        Long sideId = jdbc.queryForObject(
                "INSERT INTO game_side (game_id, side_number) VALUES (?, 1) RETURNING id", Long.class, gameId);
        putOnTeam(userId, sideId);
    }

    Long teamNamed(String name, Long gameId) {
        return jdbc.queryForObject(
                "SELECT id FROM (%s) WHERE game_id = ? AND name = ?".formatted(NAMED_SIDE), Long.class, gameId, name);
    }

    Long sideOrNull(Long userId, Long gameId) {
        return DataAccessUtils.singleResult(jdbc.queryForList("""
                SELECT gp.side_id FROM game_athlete gp JOIN person p ON p.id = gp.person_id
                WHERE gp.game_id = ? AND p.user_id = ?
                """, Long.class, gameId, userId));
    }

    String addToTeam(Object teamId, Object userId) {
        return RosterMutations.addToTeam(gameOfTeam(idOf(teamId)), teamId, userId);
    }

    String addGuestToTeam(Object teamId, String name) {
        return RosterMutations.addGuestToTeam(gameOfTeam(idOf(teamId)), teamId, name);
    }

    String takeOff(Object sideId, Object... userIds) {
        return RosterMutations.removeAthletes(
                gameOfTeam(idOf(sideId)),
                Arrays.stream(userIds)
                        .map(userId -> placeOn(idOf(sideId), idOf(userId)))
                        .toArray());
    }

    Long placeOn(Long sideId, Long userId) {
        return jdbc
                .queryForList(
                        "SELECT gp.id FROM game_athlete gp JOIN person p ON p.id = gp.person_id"
                                + " WHERE gp.side_id = ? AND p.user_id = ?",
                        Long.class,
                        sideId,
                        userId)
                .stream()
                .findFirst()
                .orElse(NO_PLACE);
    }

    Long placeOf(Object gameId, Object userId) {
        return jdbc
                .queryForList(
                        "SELECT gp.id FROM game_athlete gp JOIN person p ON p.id = gp.person_id"
                                + " WHERE gp.game_id = ? AND p.user_id = ? ORDER BY gp.id",
                        Long.class,
                        idOf(gameId),
                        idOf(userId))
                .stream()
                .findFirst()
                .orElse(NO_PLACE);
    }

    private static Long idOf(Object id) {
        return Long.valueOf(id.toString());
    }

    Long singlesSideOfTheGuest(Long gameId) {
        return jdbc.queryForObject("""
                SELECT gp.side_id FROM game_athlete gp JOIN person p ON p.id = gp.person_id
                WHERE gp.game_id = ? AND p.user_id IS NULL
                """, Long.class, gameId);
    }

    int countSides() {
        return jdbc.queryForObject("SELECT count(*) FROM game_side", Integer.class);
    }

    int giveLowerIdToTheSecondSide(Long gameId) {
        return jdbc.update("""
                WITH second_side AS (SELECT id FROM game_side WHERE game_id = ? AND side_number = 2),
                     athletes AS (
                         UPDATE game_athlete SET side_id = -side_id
                         WHERE side_id IN (SELECT id FROM second_side))
                UPDATE game_side SET id = -id WHERE id IN (SELECT id FROM second_side)
                """, gameId);
    }

    Long gameOfTeam(Long teamId) {
        return jdbc.queryForObject("SELECT game_id FROM game_side WHERE id = ?", Long.class, teamId);
    }

    String nameOfTeam(Long teamId) {
        return jdbc.queryForObject("SELECT name FROM game_side WHERE id = ?", String.class, teamId);
    }

    List<Long> leagueTeamsIn(Long gameId) {
        return jdbc.queryForList(
                "SELECT league_team_id FROM game_side WHERE game_id = ? ORDER BY side_number", Long.class, gameId);
    }

    void putOnTeam(Long userId, Long teamId) {
        putPersonOnTeam(
                jdbc.queryForObject("SELECT id FROM person WHERE user_id = ? AND source IS NULL", Long.class, userId),
                teamId);
    }

    private void putPersonOnTeam(Long personId, Long teamId) {
        jdbc.update(
                "INSERT INTO game_athlete (game_id, side_id, person_id) SELECT game_id, id, ? FROM game_side WHERE id = ?",
                personId,
                teamId);
    }

    void putGuestOnTeam(String name, Long addedByUserId, Long teamId) {
        Long guestId = jdbc.queryForObject(
                "INSERT INTO person (name, added_by_user_id, source) VALUES (?, ?, 'ORGANIZER') RETURNING id",
                Long.class,
                name,
                addedByUserId);
        putPersonOnTeam(guestId, teamId);
    }

    void giveAnAccount(String guestName, Long userId) {
        jdbc.update("UPDATE person SET user_id = ? WHERE id = ?", userId, guestNamed(guestName));
    }

    Long guestNamed(String name) {
        return jdbc.queryForObject("SELECT id FROM person WHERE name = ?", Long.class, name);
    }

    List<Long> guestIdsIn(Long gameId) {
        return jdbc.queryForList("""
                SELECT p.id FROM game_athlete gp JOIN person p ON p.id = gp.person_id
                WHERE gp.game_id = ? AND p.user_id IS NULL ORDER BY gp.id
                """, Long.class, gameId);
    }

    void sayOut(Long userId, Long gameId) {
        int changed = jdbc.update(
                "UPDATE game_athlete gp SET answer = 'OUT' FROM person p"
                        + " WHERE p.id = gp.person_id AND gp.game_id = ? AND p.user_id = ?",
                gameId,
                userId);
        assertThat(changed).isEqualTo(1);
    }

    void letTheStartPass(String gameId) {
        jdbc.update("UPDATE game SET start_date = now() - INTERVAL '1 hour' WHERE id = ?", Long.valueOf(gameId));
    }

    void startIn(String gameId, Duration untilTheStart) {
        jdbc.update(
                "UPDATE game SET start_date = now() + make_interval(secs => ?), end_date = NULL WHERE id = ?",
                untilTheStart.toSeconds(),
                Long.valueOf(gameId));
    }

    void takeEverybodyOut(String gameId) {
        jdbc.update("DELETE FROM game_athlete WHERE game_id = ?", Long.valueOf(gameId));
        jdbc.update("DELETE FROM game_side WHERE game_id = ?", Long.valueOf(gameId));
    }

    void takeOffTeam(Long userId, Long teamId) {
        jdbc.update(
                "DELETE FROM game_athlete gp USING person p WHERE p.id = gp.person_id AND gp.side_id = ? AND p.user_id = ?",
                teamId,
                userId);
    }

    List<Long> membersOfTeam(Long teamId) {
        return jdbc.queryForList(
                "SELECT p.user_id FROM game_athlete gp JOIN person p ON p.id = gp.person_id"
                        + " WHERE gp.side_id = ? AND gp.plays AND p.user_id IS NOT NULL ORDER BY p.user_id",
                Long.class,
                teamId);
    }

    Map<String, Object> memberRow(Long teamId, Long userId) {
        return jdbc.queryForMap(
                "SELECT gp.xmin::text AS written_by, gp.* FROM game_athlete gp JOIN person p ON p.id = gp.person_id"
                        + " WHERE gp.side_id = ? AND p.user_id = ?",
                teamId,
                userId);
    }

    List<Map<String, Object>> guestRows(Long teamId) {
        return jdbc.queryForList(
                "SELECT gp.xmin::text AS written_by, gp.* FROM game_athlete gp JOIN person p ON p.id = gp.person_id"
                        + " WHERE gp.side_id = ? AND p.user_id IS NULL ORDER BY gp.person_id",
                teamId);
    }

    List<String> guestNamesOnTeam(Long teamId) {
        return jdbc.queryForList("""
                SELECT p.name FROM game_athlete gp JOIN person p ON p.id = gp.person_id
                WHERE gp.side_id = ? AND p.user_id IS NULL ORDER BY p.id
                """, String.class, teamId);
    }

    List<Long> accountOrNullOnEachSinglesSide(Long gameId) {
        return jdbc.queryForList("""
                SELECT p.user_id FROM game_side s
                LEFT JOIN game_athlete gp ON gp.side_id = s.id
                LEFT JOIN person p ON p.id = gp.person_id
                WHERE s.game_id = ? ORDER BY s.side_number
                """, Long.class, gameId);
    }

    boolean singlesSideHasNoAthlete(Long sideId) {
        return jdbc.queryForObject(
                "SELECT NOT EXISTS (SELECT 1 FROM game_athlete gp WHERE gp.side_id = s.id) FROM game_side s WHERE s.id = ?",
                Boolean.class,
                sideId);
    }

    List<String> guestNames() {
        return jdbc.queryForList("SELECT name FROM person WHERE source IS NOT NULL ORDER BY id", String.class);
    }

    List<String> guestNamesAddedBy(Long userId) {
        return jdbc.queryForList(
                "SELECT name FROM person WHERE added_by_user_id = ? ORDER BY id", String.class, userId);
    }

    List<String> sourcesOfGuestsNamed(String name) {
        return jdbc.queryForList("SELECT source FROM person WHERE name = ?", String.class, name);
    }

    Long guestIdThatNeverExisted() {
        return jdbc.queryForObject("SELECT max(id) FROM person", Long.class) + 1000;
    }

    void enterPoints(Long teamId, int points) {
        jdbc.update("INSERT INTO points_score (side_id, points) VALUES (?, ?)", teamId, points);
    }

    List<Integer> pointsOfTeams(Long... teamIds) {
        return Arrays.stream(teamIds)
                .flatMap(
                        teamId -> jdbc
                                .queryForList(
                                        "SELECT points FROM points_score WHERE side_id = ?", Integer.class, teamId)
                                .stream())
                .toList();
    }

    List<Map<String, Object>> tennisSetsOfSinglesSide(Long sideId) {
        return jdbc.queryForList("""
                SELECT s.set_number, s.games FROM tennis_score t
                LEFT JOIN tennis_score_set s ON s.tennis_score_id = t.id
                WHERE t.side_id = ? ORDER BY s.set_number
                """, sideId);
    }

    Long auditedWinner(Long gameId, String action) {
        return jdbc.queryForObject(
                "SELECT winner_side_id FROM game_result_audit WHERE game_id = ? AND action = ?",
                Long.class,
                gameId,
                action);
    }

    List<Map<String, Object>> savedSidesAthletesAndScores() {
        return Stream.of(
                        "SELECT * FROM game_side ORDER BY id",
                        "SELECT * FROM game_athlete ORDER BY id",
                        "SELECT * FROM points_score ORDER BY id",
                        "SELECT * FROM sets_score ORDER BY id",
                        "SELECT * FROM sets_score_set ORDER BY sets_score_id, set_number",
                        "SELECT * FROM tennis_score ORDER BY id",
                        "SELECT * FROM tennis_score_set ORDER BY tennis_score_id, set_number")
                .flatMap(query -> jdbc.queryForList(query).stream())
                .toList();
    }

    void lockGameOf(Long sideId) {
        jdbc.queryForObject("SELECT id FROM game WHERE id = ? FOR UPDATE", Long.class, gameOfTeam(sideId));
    }

    void lockSide(Long sideId) {
        jdbc.queryForObject("SELECT id FROM game_side WHERE id = ? FOR UPDATE", Long.class, sideId);
    }

    void lockTeamOrFail(Long teamId) {
        jdbc.queryForObject("SELECT id FROM game_side WHERE id = ? FOR UPDATE NOWAIT", Long.class, teamId);
    }

    void lockTeamsOf(Long gameId) {
        jdbc.queryForList("SELECT id FROM game_side WHERE game_id = ? FOR UPDATE", Long.class, gameId);
    }

    void lockTheOnlyMemberOf(Long teamId) {
        jdbc.queryForObject("SELECT id FROM game_athlete WHERE side_id = ? FOR UPDATE", Long.class, teamId);
    }

    List<Long> teamsNobodyIsDeleting(Long gameId) {
        return jdbc.queryForList("SELECT id FROM game_side WHERE game_id = ? FOR KEY SHARE NOWAIT", Long.class, gameId);
    }
}
