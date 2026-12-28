package com.wilton.playground.integration;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.jdbc.core.JdbcTemplate;

class RosterTestFixtures {

    static final String TEAM_LOCK = "from team_instance";
    static final String SINGLES_SIDES = "individual_participant";

    private static final String SIDES = """
            (SELECT id, game_id, side_number FROM team_instance
             UNION ALL
             SELECT id, game_id, side_number FROM individual_participant) side
            """;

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
    }

    List<Long> sidesOf(Long gameId) {
        return jdbc.queryForList(
                "SELECT id FROM " + SIDES + " WHERE game_id = ? ORDER BY side_number", Long.class, gameId);
    }

    List<Long> teamsOf(Long gameId) {
        return jdbc.queryForList(
                "SELECT id FROM team_instance WHERE game_id = ? ORDER BY side_number", Long.class, gameId);
    }

    Long teamNamed(String name, Long gameId) {
        return jdbc.queryForObject(
                "SELECT id FROM team_instance WHERE game_id = ? AND name = ?", Long.class, gameId, name);
    }

    Long sideOrNull(Long userId, Long gameId) {
        return DataAccessUtils.singleResult(jdbc.queryForList("""
                SELECT t.id FROM team_instance t JOIN team_instance_members m ON m.team_instance_id = t.id
                WHERE t.game_id = ? AND m.user_id = ?
                UNION ALL
                SELECT id FROM individual_participant WHERE game_id = ? AND user_id = ?
                """, Long.class, gameId, userId, gameId, userId));
    }

    Long singlesSideOfTheGuest(Long gameId) {
        return jdbc.queryForObject(
                "SELECT id FROM individual_participant WHERE game_id = ? AND guest_participant_id IS NOT NULL",
                Long.class,
                gameId);
    }

    Long sideOfThePromotedGuest(Long gameId) {
        return jdbc.queryForObject(
                "SELECT promoted_guest_participant_id FROM occurrence_rsvp WHERE resolved_to_game_id = ?",
                Long.class,
                gameId);
    }

    int countSides() {
        return jdbc.queryForObject("SELECT count(*) FROM " + SIDES, Integer.class);
    }

    int giveLowerIdToTheSecondSide(Long gameId) {
        return Stream.of("team_instance", "individual_participant")
                .mapToInt(table ->
                        jdbc.update("UPDATE " + table + " SET id = -id WHERE game_id = ? AND side_number = 2", gameId))
                .sum();
    }

    Long gameOfTeam(Long teamId) {
        return jdbc.queryForObject("SELECT game_id FROM team_instance WHERE id = ?", Long.class, teamId);
    }

    String nameOfTeam(Long teamId) {
        return jdbc.queryForObject("SELECT name FROM team_instance WHERE id = ?", String.class, teamId);
    }

    List<Long> leagueTeamsIn(Long gameId) {
        return jdbc.queryForList(
                "SELECT source_team_id FROM team_instance WHERE game_id = ? ORDER BY side_number", Long.class, gameId);
    }

    void putOnTeam(Long userId, Long teamId) {
        jdbc.update("INSERT INTO team_instance_members (team_instance_id, user_id) VALUES (?, ?)", teamId, userId);
    }

    void takeOffTeam(Long userId, Long teamId) {
        jdbc.update("DELETE FROM team_instance_members WHERE team_instance_id = ? AND user_id = ?", teamId, userId);
    }

    List<Long> membersOfTeam(Long teamId) {
        return jdbc.queryForList(
                "SELECT user_id FROM team_instance_members WHERE team_instance_id = ? ORDER BY user_id",
                Long.class,
                teamId);
    }

    List<String> guestNamesOnTeam(Long teamId) {
        return jdbc.queryForList("""
                SELECT g.display_name FROM team_instance_guests tg
                JOIN guest_participant g ON g.id = tg.guest_participant_id
                WHERE tg.team_instance_id = ? ORDER BY g.id
                """, String.class, teamId);
    }

    List<Long> accountOrNullOnEachSinglesSide(Long gameId) {
        return jdbc.queryForList(
                "SELECT user_id FROM individual_participant WHERE game_id = ? ORDER BY side_number",
                Long.class,
                gameId);
    }

    boolean singlesSideHasNoPlayer(Long sideId) {
        return jdbc.queryForObject(
                "SELECT user_id IS NULL AND vacated_at IS NOT NULL FROM individual_participant WHERE id = ?",
                Boolean.class,
                sideId);
    }

    List<String> guestNames() {
        return jdbc.queryForList("SELECT display_name FROM guest_participant ORDER BY id", String.class);
    }

    List<String> guestNamesAddedBy(Long userId) {
        return jdbc.queryForList(
                "SELECT display_name FROM guest_participant WHERE added_by_user_id = ? ORDER BY id",
                String.class,
                userId);
    }

    List<String> sourcesOfGuestsNamed(String name) {
        return jdbc.queryForList("SELECT source FROM guest_participant WHERE display_name = ?", String.class, name);
    }

    Long saveRsvpGuest(String name, Long addedByUserId) {
        return jdbc.queryForObject(
                "INSERT INTO guest_participant (display_name, added_by_user_id, source) VALUES (?, ?, 'RSVP')"
                        + " RETURNING id",
                Long.class,
                name,
                addedByUserId);
    }

    Long guestIdThatNeverExisted() {
        return jdbc.queryForObject("SELECT max(id) FROM guest_participant", Long.class) + 1000;
    }

    void enterPoints(Long teamId, int points) {
        jdbc.update("INSERT INTO points_score (team_instance_id, points) VALUES (?, ?)", teamId, points);
    }

    List<Integer> pointsOfTeams(Long... teamIds) {
        return Arrays.stream(teamIds)
                .flatMap(teamId -> jdbc
                        .queryForList(
                                "SELECT points FROM points_score WHERE team_instance_id = ?", Integer.class, teamId)
                        .stream())
                .toList();
    }

    List<Map<String, Object>> tennisSetsOfSinglesSide(Long sideId) {
        return jdbc.queryForList("""
                SELECT s.set_number, s.games FROM tennis_score t
                LEFT JOIN tennis_score_set s ON s.tennis_score_id = t.id
                WHERE t.individual_participant_id = ? ORDER BY s.set_number
                """, sideId);
    }

    Long auditedWinner(Long gameId, String action) {
        return jdbc.queryForObject(
                "SELECT winner_team_instance_id FROM game_result_audit WHERE game_id = ? AND action = ?",
                Long.class,
                gameId,
                action);
    }

    List<Map<String, Object>> savedSidesPlayersAndScores() {
        return Stream.of(
                        "SELECT * FROM team_instance ORDER BY id",
                        "SELECT * FROM team_instance_members ORDER BY team_instance_id, user_id",
                        "SELECT * FROM team_instance_guests ORDER BY team_instance_id, guest_participant_id",
                        "SELECT * FROM individual_participant ORDER BY id",
                        "SELECT * FROM points_score ORDER BY id",
                        "SELECT * FROM sets_score ORDER BY id",
                        "SELECT * FROM sets_score_set ORDER BY sets_score_id, set_number",
                        "SELECT * FROM tennis_score ORDER BY id",
                        "SELECT * FROM tennis_score_set ORDER BY tennis_score_id, set_number")
                .flatMap(query -> jdbc.queryForList(query).stream())
                .toList();
    }

    void lockTeam(Long teamId) {
        jdbc.queryForObject("SELECT id FROM team_instance WHERE id = ? FOR UPDATE", Long.class, teamId);
    }

    void lockTeamOrFail(Long teamId) {
        jdbc.queryForObject("SELECT id FROM team_instance WHERE id = ? FOR UPDATE NOWAIT", Long.class, teamId);
    }

    void lockTeamsOf(Long gameId) {
        jdbc.queryForList("SELECT id FROM team_instance WHERE game_id = ? FOR UPDATE", Long.class, gameId);
    }

    void lockTheOnlyMemberOf(Long teamId) {
        jdbc.queryForObject(
                "SELECT user_id FROM team_instance_members WHERE team_instance_id = ? FOR UPDATE", Long.class, teamId);
    }

    void lockSinglesSide(Long sideId) {
        jdbc.queryForObject("SELECT id FROM individual_participant WHERE id = ? FOR UPDATE", Long.class, sideId);
    }

    List<Long> teamsNobodyIsDeleting(Long gameId) {
        return jdbc.queryForList(
                "SELECT id FROM team_instance WHERE game_id = ? FOR KEY SHARE NOWAIT", Long.class, gameId);
    }
}
