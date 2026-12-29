package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.core.domain.GameAthlete;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class GameAthleteRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private GameAthleteRepository gameAthleteRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private long aliceId;
    private long bobId;
    private long alicePersonId;
    private long bobPersonId;
    private long gameId;
    private long sideId;

    @BeforeEach
    void setUp() {
        aliceId = insertUser(1L, "alice");
        bobId = insertUser(2L, "bob");
        alicePersonId = insertOwnPerson(aliceId);
        bobPersonId = insertOwnPerson(bobId);
        gameId = insertGame();
        sideId = insertSide(gameId);
    }

    @Nested
    @Tag("conventions")
    class WhatTheTableRefuses {

        @Test
        void aSecondPlaceOfAPersonInAGame() {
            insertPlayer(gameId, sideId, alicePersonId);
            long otherSideId = insertSide(gameId);

            assertViolates("game_athlete_game_person_uq", () -> insertPlayer(gameId, otherSideId, alicePersonId));
        }

        @Test
        void aSideOfAnotherGame() {
            long sideOfAnotherGameId = insertSide(insertGame());

            assertViolates("fk_game_athlete_side", () -> insertPlayer(gameId, sideOfAnotherGameId, alicePersonId));
        }

        @Test
        void aRequestThatPlacedSomeoneInTheGame() {
            UUID requestId = UUID.randomUUID();
            insertPlayer(gameId, sideId, alicePersonId, requestId);

            assertViolates("game_athlete_request_uidx", () -> insertPlayer(gameId, sideId, bobPersonId, requestId));
        }

        @Test
        void deletingAPersonWhoPlays() {
            insertPlayer(gameId, sideId, alicePersonId);

            assertViolates(
                    "fk_game_athlete_person", () -> jdbc.update("DELETE FROM person WHERE id = ?", alicePersonId));
        }

        private void assertViolates(String constraint, ThrowingCallable write) {
            assertThatThrownBy(write)
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("\"" + constraint + "\"");
        }
    }

    @Test
    void theSamePerson_playsInManyGames() {
        long otherGameId = insertGame();
        insertPlayer(gameId, sideId, alicePersonId);
        insertPlayer(otherGameId, insertSide(otherGameId), alicePersonId);

        assertThat(countPlayers()).isEqualTo(2);
    }

    @Test
    void aDeletedSide_takesItsPlayersWithIt() {
        insertPlayer(gameId, sideId, alicePersonId);

        jdbc.update("DELETE FROM game_side WHERE id = ?", sideId);

        assertThat(countPlayers()).isZero();
    }

    @Test
    void theAccountsOfAGame_areThoseOfItsPlayers_alsoWhereTheyBeganAsAGuest() {
        insertPlayer(gameId, sideId, alicePersonId);
        insertPlayer(gameId, insertSide(gameId), insertGuest("Bo", bobId));
        insertPlayer(gameId, sideId, insertGuest("Cy", null));

        assertThat(gameAthleteRepository.findUserIdsByGameId(gameId)).containsExactlyInAnyOrder(aliceId, bobId);
        assertThat(gameAthleteRepository.findUserIdsInGame(gameId, Set.of(bobId, 99L)))
                .containsExactly(bobId);
        assertThat(gameAthleteRepository.findUserIdsByGameId(insertGame())).isEmpty();
    }

    @Test
    void thePlayersOfASide_areItsAccounts_andItsPersonsWithoutOne_inTheOrderTheyWerePlaced() {
        insertPlayer(gameId, sideId, insertGuest("Bo", bobId));
        insertPlayer(gameId, sideId, insertGuest("Cy", null));
        insertPlayer(gameId, sideId, alicePersonId);
        insertPlayer(gameId, sideId, insertGuest("Al", null));

        assertThat(gameAthleteRepository.findAccountsBySideIdIn(List.of(sideId)))
                .extracting(SideAccountRow::getSideId, row -> row.getUser().getId())
                .containsExactly(tuple(sideId, bobId), tuple(sideId, aliceId));
        assertThat(gameAthleteRepository.findBySide_IdInAndPerson_UserIdIsNullOrderByIdAsc(List.of(sideId)))
                .extracting(GameAthlete::getPerson)
                .extracting(person -> person.getName())
                .containsExactly("Cy", "Al");
    }

    @Test
    void deletingAccountsFromASide_takesThemOffItOnly_howeverTheyCameThere() {
        long otherGameId = insertGame();
        insertPlayer(gameId, sideId, alicePersonId);
        insertPlayer(gameId, sideId, insertGuest("Bo", bobId));
        insertPlayer(gameId, sideId, insertGuest("Cy", null));
        insertPlayer(otherGameId, insertSide(otherGameId), alicePersonId);

        gameAthleteRepository.deleteBySideIdAndUserIdIn(sideId, Set.of(aliceId, bobId));

        assertThat(gameAthleteRepository.findUserIdsByGameId(gameId)).isEmpty();
        assertThat(gameAthleteRepository.countBySide_Id(sideId)).isEqualTo(1);
        assertThat(gameAthleteRepository.findUserIdsByGameId(otherGameId)).containsExactly(aliceId);
    }

    private long countPlayers() {
        return jdbc.queryForObject("SELECT count(*) FROM game_athlete", Long.class);
    }

    private long insertUser(long id, String username) {
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, locale) VALUES (?, ?, ?, 'en')",
                id,
                "player-sub-" + id,
                username);
        return id;
    }

    private long insertOwnPerson(long userId) {
        return jdbc.queryForObject("INSERT INTO person (user_id) VALUES (?) RETURNING id", Long.class, userId);
    }

    private long insertGuest(String name, Long userId) {
        return jdbc.queryForObject(
                "INSERT INTO person (user_id, name, added_by_user_id, source)"
                        + " VALUES (?, ?, ?, 'ORGANIZER') RETURNING id",
                Long.class,
                userId,
                name,
                aliceId);
    }

    private long insertGame() {
        return jdbc.queryForObject(
                "INSERT INTO game (sport_type, game_status, start_date, time_zone)"
                        + " VALUES ('BASKETBALL', 'SCHEDULED', now(), 'UTC') RETURNING id",
                Long.class);
    }

    private long insertSide(long gameId) {
        return jdbc.queryForObject(
                "INSERT INTO game_side (game_id, side_number)"
                        + " VALUES (?, 1 + (SELECT count(*) FROM game_side WHERE game_id = ?)) RETURNING id",
                Long.class,
                gameId,
                gameId);
    }

    private void insertPlayer(long gameId, long sideId, long personId) {
        insertPlayer(gameId, sideId, personId, null);
    }

    private void insertPlayer(long gameId, long sideId, long personId, UUID requestId) {
        jdbc.update(
                "INSERT INTO game_athlete (game_id, side_id, person_id, request_id) VALUES (?, ?, ?, ?)",
                gameId,
                sideId,
                personId,
                requestId);
    }
}
