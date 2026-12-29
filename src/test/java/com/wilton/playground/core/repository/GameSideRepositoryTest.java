package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.core.domain.GameSide;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class GameSideRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private GameSideRepository gameSideRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private Long user1Id;
    private Long user2Id;
    private Long user3Id;
    private Long gameId;
    private Long teamId;

    @BeforeEach
    void setUp() {
        user1Id = insertUser(1L, "alice");
        user2Id = insertUser(2L, "bob");
        user3Id = insertUser(3L, "charlie");

        gameId = insertGame();
        teamId = insertTeam(gameId);
    }

    @Nested
    class FindSideOfUser {

        @Test
        void isTheSideOfTheirPlace_alsoWhereTheyBeganAsAGuest_andNoneWithoutAPlace() {
            Long otherTeamId = insertTeam(gameId);
            placeAccount(gameId, teamId, user1Id);
            place(gameId, otherTeamId, insertGuest("Bo", user2Id));

            assertThat(gameSideRepository.findSideOfUser(gameId, user1Id))
                    .get()
                    .extracting(GameSide::getId)
                    .isEqualTo(teamId);
            assertThat(gameSideRepository.findSideOfUser(gameId, user2Id))
                    .get()
                    .extracting(GameSide::getId)
                    .isEqualTo(otherTeamId);
            assertThat(gameSideRepository.findSideOfUser(gameId, user3Id)).isEmpty();
        }
    }

    @Nested
    class RosterRows {

        @Test
        void findRosterRowsByIdIn_oneRowPerPlayer_andOneWithoutAPlayerForAnEmptyTeam() {
            Long player1Id = placeAccount(gameId, teamId, user1Id);
            Long guestPlayerId = place(gameId, teamId, insertGuest("Cy", null));
            Long otherGameId = insertGame();
            Long emptyTeamId = insertTeam(otherGameId);

            List<SideRosterRow> rows = gameSideRepository.findRosterRowsByIdIn(List.of(teamId, emptyTeamId, 999_999L));

            assertThat(rows)
                    .extracting(
                            SideRosterRow::getSideId,
                            SideRosterRow::getGameId,
                            SideRosterRow::getPlayerId,
                            SideRosterRow::getUserId)
                    .containsExactlyInAnyOrder(
                            tuple(teamId, gameId, player1Id, user1Id),
                            tuple(teamId, gameId, guestPlayerId, null),
                            tuple(emptyTeamId, otherGameId, null, null));
        }

        @Test
        void findRosterRowsByGameId_everyTeamOfTheGame() {
            placeAccount(gameId, teamId, user1Id);
            placeAccount(gameId, teamId, user2Id);
            Long emptyTeamId = insertTeam(gameId);
            Long otherGameId = insertGame();
            placeAccount(otherGameId, insertTeam(otherGameId), user3Id);

            List<SideRosterRow> rows = gameSideRepository.findRosterRowsByGameId(gameId);

            assertThat(rows)
                    .extracting(SideRosterRow::getSideId, SideRosterRow::getGameId, SideRosterRow::getUserId)
                    .containsExactlyInAnyOrder(
                            tuple(teamId, gameId, user1Id),
                            tuple(teamId, gameId, user2Id),
                            tuple(emptyTeamId, gameId, null));
        }
    }

    private Long insertUser(Long id, String username) {
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, locale) VALUES (?, ?, ?, 'en')",
                id,
                "test-sub-" + id,
                username);
        jdbc.update("INSERT INTO person (user_id) VALUES (?)", id);
        return id;
    }

    private Long insertGuest(String name, Long userId) {
        return jdbc.queryForObject(
                "INSERT INTO person (user_id, name, added_by_user_id, source)"
                        + " VALUES (?, ?, ?, 'ORGANIZER') RETURNING id",
                Long.class,
                userId,
                name,
                user1Id);
    }

    private Long insertGame() {
        return jdbc.queryForObject(
                "INSERT INTO game (sport_type, game_status, start_date, time_zone)"
                        + " VALUES ('BASKETBALL', 'SCHEDULED', now(), 'UTC') RETURNING id",
                Long.class);
    }

    private Long insertTeam(Long gameId) {
        return jdbc.queryForObject(
                "INSERT INTO game_side (game_id, side_number)"
                        + " VALUES (?, 1 + (SELECT count(*) FROM game_side WHERE game_id = ?)) RETURNING id",
                Long.class,
                gameId,
                gameId);
    }

    private Long placeAccount(Long gameId, Long teamId, Long userId) {
        return place(
                gameId,
                teamId,
                jdbc.queryForObject("SELECT id FROM person WHERE user_id = ? AND source IS NULL", Long.class, userId));
    }

    private Long place(Long gameId, Long teamId, Long personId) {
        return jdbc.queryForObject(
                "INSERT INTO game_athlete (game_id, side_id, person_id) VALUES (?, ?, ?) RETURNING id",
                Long.class,
                gameId,
                teamId,
                personId);
    }
}
