package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.common.security.queryplan.AttributeMapping.PredicateMapping;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.security.GameVisibilityAttributeMaps;
import com.wilton.playground.user.domain.Person;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class GameAthletePlaysTest extends AbstractDataJpaTest {

    @Autowired
    private GameAthleteRepository gameAthleteRepository;

    @Autowired
    private GameSideRepository gameSideRepository;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private OwnedGuestRepository ownedGuestRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private Long aliceId;
    private Long bobId;
    private Long alicePersonId;
    private Long bobPersonId;
    private Long groupId;
    private Long gameId;
    private Long sideId;

    @BeforeEach
    void setUp() {
        aliceId = insertUser(1L, "alice");
        bobId = insertUser(2L, "bob");
        alicePersonId = insertOwnPerson(aliceId);
        bobPersonId = insertOwnPerson(bobId);
        groupId = new CommunityRows(jdbc).group(aliceId, "Plays Test");
        gameId = insertGame();
        sideId = insertSide(1);
    }

    @Nested
    @Tag("conventions")
    class WhatARowMeans {

        @ParameterizedTest(name = "answer {0}, on a side {1}: plays {2}")
        @CsvSource({
            "IN,      false, true",
            "IN,      true,  true",
            ",        true,  true",
            ",        false, false",
            "WAITING, false, false",
            "OUT,     false, false",
            "OUT,     true,  false"
        })
        void playsIsComputedFromTheAnswerAndTheSide(String answer, boolean onASide, boolean plays) {
            Long id = insertAnswer(answer, onASide, "WAITING".equals(answer));

            assertThat(jdbc.queryForObject("SELECT plays FROM game_athlete WHERE id = ?", Boolean.class, id))
                    .isEqualTo(plays);
        }

        @ParameterizedTest(name = "answer {0}, on a side {1}, with a time {2}")
        @CsvSource({
            "WAITING, false, false, game_athlete_waiting_since_when",
            "OUT,     false, true,  game_athlete_waiting_since_when",
            ",        false, true,  game_athlete_waiting_since_when",
            "WAITING, true,  true,  game_athlete_waits_without_side",
            "MAYBE,   false, false, game_athlete_answer_check"
        })
        void refused(String answer, boolean onASide, boolean withATime, String constraint) {
            assertThatThrownBy(() -> insertAnswer(answer, onASide, withATime))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("\"" + constraint + "\"");
        }

        private Long insertAnswer(String answer, boolean onASide, boolean withATime) {
            return jdbc.queryForObject(
                    "INSERT INTO game_athlete (game_id, side_id, person_id, answer, waiting_since)"
                            + " VALUES (?, ?, ?, ?, CASE WHEN ? THEN now() END) RETURNING id",
                    Long.class,
                    gameId,
                    onASide ? sideId : null,
                    alicePersonId,
                    answer,
                    withATime);
        }
    }

    @Test
    void theEntityReadsPlaysBack_afterItIsSaved_andAfterItIsChanged() {
        GameAthlete athlete = gameAthleteRepository.saveAndFlush(new GameAthlete(
                entityManager.find(GameSide.class, sideId), entityManager.find(Person.class, alicePersonId)));
        assertThat(athlete.isPlays()).isTrue();

        athlete.sayOut();
        gameAthleteRepository.flush();

        assertThat(athlete.isPlays()).isFalse();
    }

    @Nested
    class SomebodyWhoCannotCome {

        private Long aliceAthleteId;
        private Long bobAthleteId;

        @BeforeEach
        void bobPlaysAndAliceSaidOut() {
            aliceAthleteId = insertAthlete(alicePersonId);
            bobAthleteId = insertAthlete(bobPersonId);
            sayOut(alicePersonId);
        }

        @Test
        void isNotAmongTheAccountsOfTheGame() {
            assertThat(gameAthleteRepository.findUserIdsByGameId(gameId)).containsExactly(bobId);
            assertThat(gameAthleteRepository.findUserIdsOnASide(gameId, Set.of(aliceId, bobId)))
                    .containsExactly(bobId);
            assertThat(gameAthleteRepository.findPlaceUserIdsByGameId(gameId))
                    .containsExactlyInAnyOrder(aliceId, bobId);
        }

        @Test
        void isNotAmongThoseWhoseStatisticsAreEntered_andNeitherIsWhoHasNoSide() {
            insertAthleteWithoutASide(ownGuest());

            assertThat(gameAthleteRepository.findByGame_IdAndPlaysTrueAndSideIsNotNullOrderByIdAsc(gameId))
                    .extracting(GameAthlete::getId)
                    .containsExactly(bobAthleteId);
        }

        @Test
        void isNotOnTheTeam_andTakesNoRoomThere() {
            assertThat(gameAthleteRepository.findBySide_IdInAndPlaysTrueOrderByIdAsc(List.of(sideId)))
                    .extracting(GameAthlete::getId)
                    .containsExactly(bobAthleteId);
            assertThat(gameAthleteRepository.countBySide_IdAndPlaysTrue(sideId)).isEqualTo(1);
        }

        @Test
        void isInTheStateOfTheGame_asSomebodyWhoDoesNotPlay() {
            insertAthleteWithoutASide(ownGuest());

            assertThat(gameAthleteRepository.findPlaceRowsByGameIdIn(List.of(gameId)))
                    .containsExactlyInAnyOrder(
                            new AthletePlaceRow(gameId, sideId, aliceId, GameAnswer.OUT, false, null),
                            new AthletePlaceRow(gameId, sideId, bobId, null, true, null),
                            new AthletePlaceRow(gameId, null, null, GameAnswer.IN, true, null));
        }

        @Test
        void doesNotPlayForTheLeagueTeam() {
            Long leagueTeamId = insertLeagueTeam();
            jdbc.update("UPDATE game_side SET league_team_id = ? WHERE id = ?", leagueTeamId, sideId);

            assertThat(gameSideRepository.findLeagueTeamIdsByGameIdAndUserId(gameId, aliceId))
                    .isEmpty();
            assertThat(gameSideRepository.findLeagueTeamIdsByGameIdAndUserId(gameId, bobId))
                    .containsExactly(leagueTeamId);
            assertThat(gameSideRepository.findGameIdsWhereUserIsRosterMember(List.of(gameId), aliceId))
                    .isEmpty();
            assertThat(gameSideRepository.findGameIdsWhereUserIsRosterMember(List.of(gameId), bobId))
                    .containsExactly(gameId);
        }

        @Test
        void doesNotGetTheLinkAsAPlayer() {
            assertThat(gameRepository.findMemberGameIds(List.of(gameId), aliceId))
                    .isEmpty();
            assertThat(gameRepository.findMemberGameIds(List.of(gameId), bobId)).containsExactly(gameId);
        }

        @Test
        void hasNoGameCountedOnTheirCard() {
            assertThat(gameAthleteRepository.countGamesInCommunities(
                            List.of(alicePersonId, bobPersonId), List.of(groupId)))
                    .singleElement()
                    .satisfies(row -> {
                        assertThat(row.getPersonId()).isEqualTo(bobPersonId);
                        assertThat(row.getGames()).isEqualTo(1);
                    });
        }

        @Test
        void stillHasAPlaceForThePolicies() {
            assertThat(gamesWithAPlaceOf(aliceId)).containsExactly(gameId);
            assertThat(gamesWithAPlaceOf(bobId)).containsExactly(gameId);
            assertThat(gamesWithAPlaceOf(99L)).isEmpty();
        }

        @Test
        void keepsTheirPlace_forWhoeverChangesTheTeam() {
            assertThat(gameAthleteRepository.findByGame_IdOrderByIdAsc(gameId))
                    .extracting(GameAthlete::getId)
                    .containsExactly(aliceAthleteId, bobAthleteId);
            assertThat(gameAthleteRepository.findRosterRowsInGame(gameId, List.of(aliceAthleteId)))
                    .hasSize(1);
            assertThat(gameAthleteRepository.findPersonsByGameId(gameId)).hasSize(2);
        }

        private List<Long> gamesWithAPlaceOf(Long userId) {
            PredicateMapping<Game> places =
                    (PredicateMapping<Game>) GameVisibilityAttributeMaps.<Game>forJpa(root -> root, Set.of())
                            .get("request.resource.attr.game_place_user_ids");
            return gameRepository.findAll((root, _, cb) -> places.factory().create(cb, root, "in", userId)).stream()
                    .map(Game::getId)
                    .toList();
        }
    }

    @Test
    void aGuestOfTheOrganizer_countsOnlyTheGamesTheyPlay() {
        Long guestId = ownGuest();
        insertAthlete(guestId);
        sayOut(guestId);
        assertThat(ownedGuestRepository.findOwnedGuests(aliceId, "", 10)).isEmpty();

        gameId = insertGame();
        sideId = insertSide(1);
        insertAthlete(guestId);

        assertThat(ownedGuestRepository.findOwnedGuests(aliceId, "", 10))
                .extracting(OwnedGuestRow::getGameCount)
                .containsExactly(1L);
    }

    private Long insertGame() {
        return jdbc.queryForObject(
                "INSERT INTO game (sport_type, game_status, start_date, time_zone, group_id)"
                        + " VALUES ('BASKETBALL', 'SCHEDULED', now(), 'UTC', ?) RETURNING id",
                Long.class,
                groupId);
    }

    private void sayOut(Long personId) {
        assertThat(jdbc.update(
                        "UPDATE game_athlete SET answer = 'OUT' WHERE game_id = ? AND person_id = ?", gameId, personId))
                .isEqualTo(1);
    }

    private Long insertUser(Long id, String username) {
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, locale) VALUES (?, ?, ?, 'en')",
                id,
                "plays-sub-" + id,
                username);
        return id;
    }

    private Long insertOwnPerson(Long userId) {
        return jdbc.queryForObject("INSERT INTO person (user_id) VALUES (?) RETURNING id", Long.class, userId);
    }

    private Long insertSide(int sideNumber) {
        return jdbc.queryForObject(
                "INSERT INTO game_side (game_id, side_number) VALUES (?, ?) RETURNING id",
                Long.class,
                gameId,
                sideNumber);
    }

    private Long insertAthlete(Long personId) {
        return jdbc.queryForObject(
                "INSERT INTO game_athlete (game_id, side_id, person_id) VALUES (?, ?, ?) RETURNING id",
                Long.class,
                gameId,
                sideId,
                personId);
    }

    private void insertAthleteWithoutASide(Long personId) {
        jdbc.update("INSERT INTO game_athlete (game_id, person_id, answer) VALUES (?, ?, 'IN')", gameId, personId);
    }

    private Long ownGuest() {
        return jdbc.queryForObject(
                "INSERT INTO person (name, added_by_user_id, source) VALUES ('Cy', ?, 'ORGANIZER') RETURNING id",
                Long.class,
                aliceId);
    }

    private Long insertLeagueTeam() {
        CommunityRows communities = new CommunityRows(jdbc);
        Long leagueId = communities.league(communities.organization(aliceId, "Plays Org"), aliceId, "Plays League");
        Long seasonId = jdbc.queryForObject(
                "INSERT INTO season (league_id, name) VALUES (?, 'Season') RETURNING id", Long.class, leagueId);
        return jdbc.queryForObject(
                "INSERT INTO league_team (season_id, name) VALUES (?, 'Home') RETURNING id", Long.class, seasonId);
    }
}
