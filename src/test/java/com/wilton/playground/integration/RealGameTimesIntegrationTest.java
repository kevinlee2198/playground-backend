package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RealGameTimesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String PLANNED_TIMES = "game { startDate endDate }";

    private Account owner;
    private String gameId;
    private Map<String, Object> planned;
    private Instant plannedStart;

    @BeforeEach
    void planAGameOfNinetyMinutes() {
        owner = account("real-times-owner");
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        gameId =
                groups.firstGameOwnedBy(owner.id(), groups.createSinglesSeries(groups.createGroup("Real Times Group")));
        jdbcTemplate.update(
                "UPDATE game SET start_date = '2026-04-01T18:00:00Z', end_date = '2026-04-01T19:30:00Z' WHERE id = ?",
                Long.valueOf(gameId));
        planned = change("updateGame", "description: \"Bring water\"", "UpdateGameResponse");
        plannedStart = Instant.parse((String) planned.get("startDate"));
        assertThat(planned)
                .containsEntry(
                        "endDate", plannedStart.plus(Duration.ofMinutes(90)).toString());
    }

    @Test
    void aGameStartedTwentyMinutesLate_keepsItsPlannedStartAndEnd() {
        Instant started = plannedStart.plus(Duration.ofMinutes(20));
        Instant ended = plannedStart.plus(Duration.ofMinutes(100));

        assertThat(start(started)).isEqualTo(planned);
        assertThat(end(ended)).isEqualTo(planned);

        assertRealTimes(started, ended);
    }

    @Test
    void aGameStartedEarly_canEndBeforeItsPlannedStart_andKeepsIt() {
        Instant started = plannedStart.minus(Duration.ofMinutes(120));
        Instant ended = plannedStart.minus(Duration.ofMinutes(30));

        assertThat(start(started)).isEqualTo(planned);
        assertThat(end(ended)).isEqualTo(planned);

        assertRealTimes(started, ended);
    }

    private Map<String, Object> start(Instant moment) {
        return change("startGame", "startedAt: \"%s\"".formatted(moment), "StartGameResponse");
    }

    private Map<String, Object> end(Instant moment) {
        return change("endGame", "endedAt: \"%s\"".formatted(moment), "EndGameResponse");
    }

    private Map<String, Object> change(String mutation, String input, String success) {
        Map<String, Object> answer = mutation(
                owner,
                "%s(input: { id: %s, %s })".formatted(mutation, gameId, input),
                "... on %s { %s }".formatted(success, PLANNED_TIMES));
        assertThat(answer).containsEntry("__typename", success);
        return map(answer.get("game"));
    }

    private void assertRealTimes(Instant started, Instant ended) {
        Map<String, Object> read = owner.tester()
                .document("query { game(id: %s) { startedAt endedAt } }".formatted(gameId))
                .execute()
                .path("game")
                .entity(MAP)
                .get();
        assertThat(read).containsEntry("startedAt", started.toString()).containsEntry("endedAt", ended.toString());
    }
}
