package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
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
            insertAthlete(gameId, sideId, alicePersonId);
            long otherSideId = insertSide(gameId);

            assertViolates("game_athlete_game_person_uq", () -> insertAthlete(gameId, otherSideId, alicePersonId));
        }

        @Test
        void aSideOfAnotherGame() {
            long sideOfAnotherGameId = insertSide(insertGame());

            assertViolates("fk_game_athlete_side", () -> insertAthlete(gameId, sideOfAnotherGameId, alicePersonId));
        }

        @Test
        void aRequestThatPlacedSomeoneInTheGame() {
            UUID requestId = UUID.randomUUID();
            insertAthlete(gameId, sideId, alicePersonId, requestId);

            assertViolates("game_athlete_request_uidx", () -> insertAthlete(gameId, sideId, bobPersonId, requestId));
        }

        @Test
        void deletingAPersonWhoPlays() {
            insertAthlete(gameId, sideId, alicePersonId);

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
        insertAthlete(gameId, sideId, alicePersonId);
        insertAthlete(otherGameId, insertSide(otherGameId), alicePersonId);

        assertThat(countAthletes()).isEqualTo(2);
    }

    @Test
    void aDeletedSide_takesItsAthletesWithIt() {
        insertAthlete(gameId, sideId, alicePersonId);

        jdbc.update("DELETE FROM game_side WHERE id = ?", sideId);

        assertThat(countAthletes()).isZero();
    }

    @Test
    void theAccountsOfAGame_areThoseOfItsAthletes_alsoWhereTheyBeganAsAGuest() {
        insertAthlete(gameId, sideId, alicePersonId);
        insertAthlete(gameId, insertSide(gameId), insertGuest("Bo", bobId));
        insertAthlete(gameId, sideId, insertGuest("Cy", null));

        assertThat(gameAthleteRepository.findUserIdsByGameId(gameId)).containsExactlyInAnyOrder(aliceId, bobId);
        assertThat(gameAthleteRepository.findUserIdsOnASide(gameId, Set.of(bobId, 99L)))
                .containsExactly(bobId);
        assertThat(gameAthleteRepository.findByGame_IdAndPerson_UserId(gameId, bobId))
                .isPresent();
        assertThat(gameAthleteRepository.findByGame_IdAndPerson_UserId(gameId, 99L))
                .isEmpty();
        assertThat(gameAthleteRepository.findUserIdsByGameId(insertGame())).isEmpty();
    }

    @Test
    void deletingAccountsFromASide_takesThemOffItOnly_howeverTheyCameThere() {
        long otherGameId = insertGame();
        insertAthlete(gameId, sideId, alicePersonId);
        insertAthlete(gameId, sideId, insertGuest("Bo", bobId));
        insertAthlete(gameId, sideId, insertGuest("Cy", null));
        insertAthlete(otherGameId, insertSide(otherGameId), alicePersonId);

        gameAthleteRepository.deleteBySideIdAndUserIdIn(sideId, Set.of(aliceId, bobId));

        assertThat(gameAthleteRepository.findUserIdsByGameId(gameId)).isEmpty();
        assertThat(gameAthleteRepository.countBySide_IdAndPlaysTrue(sideId)).isEqualTo(1);
        assertThat(gameAthleteRepository.findUserIdsByGameId(otherGameId)).containsExactly(aliceId);
    }

    private long countAthletes() {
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

    private void insertAthlete(long gameId, long sideId, long personId) {
        insertAthlete(gameId, sideId, personId, null);
    }

    private void insertAthlete(long gameId, long sideId, long personId, UUID requestId) {
        jdbc.update(
                "INSERT INTO game_athlete (game_id, side_id, person_id, request_id) VALUES (?, ?, ?, ?)",
                gameId,
                sideId,
                personId,
                requestId);
    }
}
