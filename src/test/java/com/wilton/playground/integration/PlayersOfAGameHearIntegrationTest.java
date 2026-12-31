package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameMovedEvent;
import com.wilton.playground.core.service.dto.event.GameResumedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GamesChangedEvent;
import com.wilton.playground.integration.StatementCounter.Statement;
import com.wilton.playground.integration.StatementCounter.Statements;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class PlayersOfAGameHearIntegrationTest extends AbstractGameRecordingIntegrationTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    private NotificationPublisher notificationPublisher;

    private Account owner;
    private Account player;

    @BeforeEach
    void signIn() {
        owner = account("players-hear-owner");
        player = account("players-hear-player");
    }

    @Test
    void aStartedGame_isToldInOneStep() throws Exception {
        String gameId = gameWithOwnerAndPlayer();
        awaitEventPublicationsDrained();

        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "The table of notifications",
                () -> jdbcTemplate.execute("LOCK TABLE notification IN SHARE MODE"))) {
            gate.hold();
            assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                    .isEqualTo("StartGameResponse");
            gate.awaitWaiterOn("insert into notification");

            assertThat(jdbcTemplate.queryForList("SELECT event_type FROM event_publication", String.class))
                    .containsExactly(GameStartedEvent.class.getName());
        }

        awaitEventPublicationsDrained();
        assertThat(jdbcTemplate.queryForList(
                        "SELECT user_id FROM notification WHERE template = 'GAME_STARTED'", Long.class))
                .containsExactlyInAnyOrder(owner.id(), player.id());
    }

    @Test
    void workThatRunsTwice_tellsEachPlayerOnce() {
        for (Object event : eventsOf(Long.valueOf(gameWithOwnerAndPlayer()))) {
            publish(event);
            publish(event);
        }

        assertThat(unfinishedWork()).isZero();
        assertThat(jdbcTemplate.queryForList("SELECT template, user_id FROM notification"))
                .extracting(row -> row.get("template"), row -> row.get("user_id"))
                .containsExactlyInAnyOrder(
                        tuple("GAME_STARTED", owner.id()),
                        tuple("GAME_STARTED", player.id()),
                        tuple("GAME_RESCHEDULED", player.id()),
                        tuple("GAME_CANCELLED", player.id()),
                        tuple("GAME_RESUMED", player.id()),
                        tuple("GAMES_CHANGED", player.id()));
    }

    @Test
    void theGameIsDeletedBeforeTheWorkRuns_nobodyIsTold_andTheWorkIsDone() {
        String gameId = gameWithOwnerAndPlayer();
        assertThat(mutationTypename(owner, "deleteGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("DeleteGameResponse");

        eventsOf(Long.valueOf(gameId)).forEach(this::publish);

        assertThat(unfinishedWork()).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM notification", Long.class))
                .isZero();
    }

    @Test
    void theWorkThatTellsIsRolledBack_nobodyIsTold() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            notificationPublisher.publish(new CreateNotificationRequest(
                    UUID.randomUUID(), NotificationTemplate.GAME_REMINDER, player.id(), Map.of("gameId", 1L)));
            status.setRollbackOnly();
        });

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM notification", Long.class))
                .isZero();
    }

    @Test
    void cancellingAGameOfTwoHundred_costsOneInsertForEachPlayer_andNothingElseMore() {
        Sides small = plannedTeams(owner, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        rosters.putOnTeam(player.id(), small.first());
        Sides large = plannedTeams(owner, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        LongStream.range(0, 200).map(number -> 9_000_000 + number).forEach(id -> {
            rosters.saveAccount(id, "players-hear-" + id, "players-hear-" + id, "Many", "Players");
            rosters.putOnTeam(id, large.first());
        });
        awaitEventPublicationsDrained();

        Statements one = cancelling(small.gameId());
        Statements twoHundred = cancelling(large.gameId());

        assertThat(inserts(one)).isEqualTo(1);
        assertThat(inserts(twoHundred)).isEqualTo(200);
        assertThat(twoHundred.count() - one.count()).as("%s", one).isEqualTo(199);
    }

    private String gameWithOwnerAndPlayer() {
        Sides sides = plannedTeams(owner, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        rosters.putOnTeam(owner.id(), sides.first());
        rosters.putOnTeam(player.id(), sides.second());
        return sides.gameId();
    }

    private List<Object> eventsOf(Long gameId) {
        return List.of(
                new GameStartedEvent(gameId),
                new GameMovedEvent(gameId, owner.id(), null, false),
                new GameCancelledEvent(gameId, owner.id()),
                new GameResumedEvent(gameId, owner.id()),
                new GamesChangedEvent(1L, owner.id(), Set.of(gameId), Set.of()));
    }

    private void publish(Object event) {
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(_ -> applicationEventPublisher.publishEvent(event));
        awaitEventPublicationsDrained();
    }

    private long unfinishedWork() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM event_publication", Long.class);
    }

    private Statements cancelling(String gameId) {
        return StatementCounter.statementsOnEveryThread(() -> {
            assertThat(mutationTypename(owner, "cancelGame(input: { gameId: %s })".formatted(gameId)))
                    .isEqualTo("CancelGameResponse");
            awaitEventPublicationsDrained();
        });
    }

    private static long inserts(Statements statements) {
        return statements.statements().stream()
                .map(Statement::sql)
                .filter(sql -> sql.startsWith("insert into notification "))
                .count();
    }
}
