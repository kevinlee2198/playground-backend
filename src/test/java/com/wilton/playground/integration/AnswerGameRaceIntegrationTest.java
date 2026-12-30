package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static com.wilton.playground.integration.RosterMutations.ANSWERED;
import static com.wilton.playground.integration.RosterMutations.addGuestToSingles;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameLockSql;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class AnswerGameRaceIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final int MANY = 50;
    private static final int PLACES = 10;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account owner;
    private Account ann;
    private Account ben;

    @BeforeEach
    void setUpPeople() {
        owner = account("answer-race-owner");
        ann = account("answer-race-ann");
        ben = account("answer-race-ben");
    }

    @Test
    void somebodyTakesTheLastPlace_whileAnotherAnswerWaitsForTheGame_soTheOtherOneWaitsInLine() throws Exception {
        String gameId = gameWithPlaces(1);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "game",
                () -> {
                    lockGame(gameId);
                    putIn(ann, gameId);
                },
                GameLockSql.SINGLE_GAME,
                () -> mutationTypename(ben, sayIn(gameId)));

        assertThat(answer).isEqualTo(ANSWERED);
        assertThat(withAnswer(gameId, "IN")).containsExactly(ann.id());
        assertThat(withAnswer(gameId, "WAITING")).containsExactly(ben.id());
    }

    @RepeatedTest(5)
    void aPlaceComesFree_whileSomebodyElseSaysIn_soNobodyWaitsBesideAFreePlace() throws Exception {
        String gameId = gameWithPlaces(1);
        assertThat(mutationTypename(ann, sayIn(gameId))).isEqualTo(ANSWERED);

        atOnce(List.of(() -> mutationTypename(ann, sayCannot(gameId)), () -> mutationTypename(ben, sayIn(gameId))));

        assertThat(withAnswer(gameId, "OUT")).containsExactly(ann.id());
        assertThat(withAnswer(gameId, "IN")).containsExactly(ben.id());
    }

    @RepeatedTest(5)
    void aPlaceComesFree_whileSomebodyWaits_soTheyGetItBeforeANewcomer() throws Exception {
        Account cat = account("answer-race-cat");
        String gameId = gameWithPlaces(1);
        assertThat(mutationTypename(ann, sayIn(gameId))).isEqualTo(ANSWERED);
        assertThat(mutationTypename(ben, sayIn(gameId))).isEqualTo(ANSWERED);

        atOnce(List.of(() -> mutationTypename(ann, sayCannot(gameId)), () -> mutationTypename(cat, sayIn(gameId))));

        assertThat(withAnswer(gameId, "IN")).containsExactly(ben.id());
        assertThat(withAnswer(gameId, "WAITING")).containsExactly(cat.id());
    }

    @Test
    void theHostSaysCannot_whileTheirGuestWaitsForTheGame_soTheGuestIsRefused() throws Exception {
        String gameId = gameWithPlaces(PLACES);
        assertThat(mutationTypename(ann, sayIn(gameId))).isEqualTo(ANSWERED);

        String added = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "game",
                () -> {
                    lockGame(gameId);
                    rosters.sayOut(ann.id(), Long.valueOf(gameId));
                },
                GameLockSql.SINGLE_GAME,
                () -> mutationTypename(ann, addGuestToSingles(gameId, "Dave")));

        assertThat(added).isEqualTo("RefusedError");
        assertThat(rosters.guestIdsIn(Long.valueOf(gameId))).isEmpty();
    }

    @Test
    void theSecondGuestIsAdded_whileAnotherOneWaitsForTheGame_soTheThirdIsRefused() throws Exception {
        String gameId = gameWithPlaces(PLACES);
        assertThat(mutationTypename(ann, sayIn(gameId))).isEqualTo(ANSWERED);
        bringAGuestOf(ann, gameId);

        String third = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "game",
                () -> {
                    lockGame(gameId);
                    bringAGuestOf(ann, gameId);
                },
                GameLockSql.SINGLE_GAME,
                () -> mutationTypename(ann, addGuestToSingles(gameId, "Finn")));

        assertThat(third).isEqualTo("RefusedError");
        assertThat(rosters.guestIdsIn(Long.valueOf(gameId))).hasSize(2);
    }

    @Test
    void aGuestIsAdded_whileTheHostsCannotWaitsForTheGame_soTheGuestIsGoneToo() throws Exception {
        String gameId = gameWithPlaces(PLACES);
        assertThat(mutationTypename(ann, sayIn(gameId))).isEqualTo(ANSWERED);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "game",
                () -> {
                    lockGame(gameId);
                    bringAGuestOf(ann, gameId);
                },
                GameLockSql.SINGLE_GAME,
                () -> mutationTypename(ann, sayCannot(gameId)));

        assertThat(answer).isEqualTo(ANSWERED);
        assertThat(rosters.guestIdsIn(Long.valueOf(gameId))).isEmpty();
    }

    @Test
    void fiftyPeopleAtOnce_fillThePlaces_andTheOthersWaitInLine() throws Exception {
        String gameId = gameWithPlaces(PLACES);
        List<Callable<String>> calls = new ArrayList<>();
        for (int number = 0; number < MANY; number++) {
            Account person = account("answer-race-many-" + number);
            calls.add(() -> mutationTypename(person, sayIn(gameId)));
        }

        atOnce(calls);

        assertThat(withAnswer(gameId, "IN")).hasSize(PLACES);
        assertThat(withAnswer(gameId, "WAITING")).hasSize(MANY - PLACES);
    }

    private static void atOnce(List<Callable<String>> calls) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(calls.size())) {
            List<Future<String>> answers = calls.stream()
                    .map(call -> pool.submit(() -> {
                        start.await();
                        return call.call();
                    }))
                    .toList();
            start.countDown();
            for (Future<String> answer : answers) {
                assertThat(answer.get(60, TimeUnit.SECONDS)).isEqualTo(ANSWERED);
            }
        }
    }

    private String gameWithPlaces(int places) {
        return comingGame(owner, BASKETBALL, "PUBLIC", Duration.ofDays(7), places);
    }

    private void lockGame(String gameId) {
        jdbcTemplate.queryForObject("SELECT id FROM game WHERE id = ? FOR UPDATE", Long.class, Long.valueOf(gameId));
    }

    private void putIn(Account person, String gameId) {
        jdbcTemplate.update(
                "INSERT INTO game_athlete (game_id, person_id, answer) SELECT ?, id, 'IN' FROM person WHERE user_id = ?",
                Long.valueOf(gameId),
                person.id());
    }

    private void bringAGuestOf(Account host, String gameId) {
        Long guestId = jdbcTemplate.queryForObject(
                "INSERT INTO person (name, added_by_user_id, source) VALUES ('Dave', ?, 'ORGANIZER') RETURNING id",
                Long.class,
                host.id());
        jdbcTemplate.update(
                "INSERT INTO game_athlete (game_id, person_id, answer, brought_by_athlete_id) VALUES (?, ?, 'IN', ?)",
                Long.valueOf(gameId),
                guestId,
                rosters.placeOf(gameId, host.id()));
    }

    private List<Long> withAnswer(String gameId, String answer) {
        return jdbcTemplate.queryForList(
                "SELECT p.user_id FROM game_athlete a JOIN person p ON p.id = a.person_id"
                        + " WHERE a.game_id = ? AND a.answer = ? ORDER BY a.waiting_since, a.id",
                Long.class,
                Long.valueOf(gameId),
                answer);
    }
}
