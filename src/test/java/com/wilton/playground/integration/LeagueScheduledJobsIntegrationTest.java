package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.OccurrenceNotificationService;
import com.wilton.playground.league.casual.service.StandingRsvpService;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit;
import com.wilton.playground.league.competition.service.LeagueGameReminderService;
import com.wilton.playground.league.competition.service.SeasonService;
import com.wilton.playground.league.job.InvitationExpirySweepJob;
import com.wilton.playground.league.job.SeasonAutoTransitionJob;
import com.wilton.playground.league.job.StandingRsvpMaterializationJob;
import com.wilton.playground.league.shared.service.InvitationService;
import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.awaitility.Awaitility;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.TriggerKey;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class LeagueScheduledJobsIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final LocalDate IN_THREE_DAYS = LocalDate.now(NEW_YORK).plusDays(3);

    private static final String NOTIFICATIONS_QUERY = """
            query {
              notifications(first: 50) { edges { node {
                __typename
                ... on SeasonStatusChangedNotification { season { id } previousStatus newStatus }
                ... on InvitationReceivedNotification { invitation { id status } }
                ... on GameSeriesOccurrenceUpcomingNotification {
                  series { id upcomingOccurrences(from: "2026-01-01", to: "2026-01-02") { localOccurrenceDate } }
                  occurrenceDate occurrence { startInstant isSkipped materializedGame { id } } game { id }
                }
                ... on GameSeriesOccurrenceReminderNotification {
                  series { id upcomingOccurrences(from: "2026-01-01", to: "2026-01-02") { localOccurrenceDate } }
                  occurrenceDate occurrence { startInstant isSkipped materializedGame { id } } game { id }
                }
                ... on GameReminderNotification { game { id } }
              } } }
            }
            """;

    @Autowired
    private EntityManagerFactory emf;

    @Autowired
    private SeasonService seasonService;

    @Autowired
    private InvitationService invitationService;

    @Autowired
    private GameSeriesService gameSeriesService;

    @Autowired
    private StandingRsvpService standingRsvpService;

    @Autowired
    private OccurrenceNotificationService occurrenceNotificationService;

    @Autowired
    private LeagueGameReminderService leagueGameReminderService;

    @Autowired
    private Scheduler scheduler;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void theTriggersAreRegistered() throws SchedulerException {
        for (String trigger : List.of(
                "afterCommitRetryTrigger",
                "seasonAutoTransitionTrigger",
                "invitationExpirySweepTrigger",
                "standingRsvpMaterializationTrigger",
                "gameSeriesUpcomingNotificationTrigger",
                "preGameReminderTrigger")) {
            assertThat(scheduler.checkExists(TriggerKey.triggerKey(trigger)))
                    .as(trigger)
                    .isTrue();
        }
    }

    @Nested
    class SeasonAutoTransition {

        @Test
        void pastEndDate_completesOnce_notifiesMembers_andBlocksReopenUntilExtended() {
            HttpGraphQlTester admin = provisionedTester("j-season-admin");
            Long leagueId = createLeague(admin, "Season Job League");
            HttpGraphQlTester member = provisionedTester("j-season-member");
            acceptInvitation(member, sendInvitation(admin, leagueId, getCurrentUserId(member)));
            Long seasonId =
                    createSeason(admin, leagueId, LocalDate.now(NEW_YORK).minusDays(1));

            SeasonAutoTransitionJob job = new SeasonAutoTransitionJob(seasonService);
            job.execute(null);
            job.execute(null);
            awaitNoIncompletePublications();

            assertThat(selectString("SELECT status FROM season WHERE id = ?", seasonId))
                    .isEqualTo("COMPLETED");
            for (HttpGraphQlTester recipient : List.of(admin, member)) {
                Map<String, Object> changed = single(notifications(recipient), "SeasonStatusChangedNotification");
                assertThat(id(changed, "season")).isEqualTo(String.valueOf(seasonId));
                assertThat(changed.get("newStatus")).isEqualTo("COMPLETED");
            }

            admin.document("""
                            mutation { setSeasonStatus(input: { seasonId: %d, status: ACTIVE }) {
                              __typename ... on SeasonEndDatePassedError { seasonId endDate }
                            } }
                            """.formatted(seasonId))
                    .execute()
                    .path("setSeasonStatus.__typename")
                    .entity(String.class)
                    .isEqualTo("SeasonEndDatePassedError")
                    .path("setSeasonStatus.endDate")
                    .entity(String.class)
                    .isEqualTo(LocalDate.now(NEW_YORK).minusDays(1).toString());

            admin.document("""
                            mutation { updateSeason(input: { seasonId: %d, endDate: "%s" }) { __typename } }
                            """.formatted(seasonId, LocalDate.now(NEW_YORK).plusDays(30)))
                    .execute()
                    .path("updateSeason.__typename")
                    .entity(String.class)
                    .isEqualTo("UpdateSeasonResponse");
            admin.document("""
                            mutation { setSeasonStatus(input: { seasonId: %d, status: ACTIVE }) { __typename } }
                            """.formatted(seasonId))
                    .execute()
                    .path("setSeasonStatus.__typename")
                    .entity(String.class)
                    .isEqualTo("SetSeasonStatusResponse");

            job.execute(null);
            assertThat(selectString("SELECT status FROM season WHERE id = ?", seasonId))
                    .isEqualTo("ACTIVE");
        }

        @Test
        void pastEndDate_archivedLeague_completedAtArchive_andTheJobSkipsIt() {
            HttpGraphQlTester admin = provisionedTester("j-archived-season-admin");
            Long leagueId = createLeague(admin, "Archived Season Job League");
            HttpGraphQlTester member = provisionedTester("j-archived-season-member");
            acceptInvitation(member, sendInvitation(admin, leagueId, getCurrentUserId(member)));
            Long seasonId =
                    createSeason(admin, leagueId, LocalDate.now(NEW_YORK).minusDays(1));
            admin.document("""
                            mutation { archiveLeague(leagueId: "%d") { __typename } }
                            """.formatted(leagueId))
                    .execute()
                    .path("archiveLeague.__typename")
                    .entity(String.class)
                    .isEqualTo("ArchiveLeagueResponse");
            awaitNoIncompletePublications();

            assertThat(selectString("SELECT status FROM season WHERE id = ?", seasonId))
                    .isEqualTo("COMPLETED");
            for (HttpGraphQlTester recipient : List.of(admin, member)) {
                assertThat(typenames(notifications(recipient))).doesNotContain("SeasonStatusChangedNotification");
            }

            execute("UPDATE season SET status = 'ACTIVE' WHERE id = ?", seasonId);
            SeasonAutoTransitionJob job = new SeasonAutoTransitionJob(seasonService);
            job.execute(null);
            job.execute(null);
            awaitNoIncompletePublications();

            assertThat(selectString("SELECT status FROM season WHERE id = ?", seasonId))
                    .isEqualTo("ACTIVE");
            for (HttpGraphQlTester recipient : List.of(admin, member)) {
                assertThat(typenames(notifications(recipient))).doesNotContain("SeasonStatusChangedNotification");
            }
        }
    }

    @Nested
    class InvitationExpiry {

        @Test
        void overdueInvitation_readsExpiredBeforeTheSweep_thenTheSweepPersistsIt() {
            HttpGraphQlTester admin = provisionedTester("j-invite-admin");
            Long leagueId = createLeague(admin, "Expiry League");
            HttpGraphQlTester invitee = provisionedTester("j-invitee");
            Long invitationId = Long.parseLong(sendInvitation(admin, leagueId, getCurrentUserId(invitee)));
            execute("UPDATE invitation SET expires_at = NOW() - INTERVAL '1 hour' WHERE id = ?", invitationId);
            awaitNoIncompletePublications();

            Map<String, Object> received = single(notifications(invitee), "InvitationReceivedNotification");
            assertThat(link(received, "invitation").get("status")).isEqualTo("EXPIRED");
            assertThat(selectString("SELECT status FROM invitation WHERE id = ?", invitationId))
                    .isEqualTo("SENT");

            new InvitationExpirySweepJob(invitationService).execute(null);

            assertThat(selectString("SELECT status FROM invitation WHERE id = ?", invitationId))
                    .isEqualTo("EXPIRED");
            assertThat(selectLong(
                            "SELECT count(*) FROM invitation WHERE id = ? AND last_event_at = expires_at",
                            invitationId))
                    .isEqualTo(1L);
            assertThat(invitationService.expireOverdueInvitations(Instant.now()))
                    .isZero();
        }
    }

    @Nested
    class GroupOccurrenceNotifications {

        @Test
        void unmaterialized_reminderReachesYesMaybeAndSilent_upcomingReachesAllButNo_eachOnce() {
            GroupFixture fx = new GroupFixture("j-unmat");
            fx.rsvp(fx.maya, "YES");
            fx.rsvp(fx.bob, "MAYBE");
            fx.rsvp(fx.carol, "NO");

            sendAllUpcoming(fx.start.minus(Duration.ofHours(20)));
            sendAllUpcoming(fx.start.minus(Duration.ofHours(20)));
            awaitNoIncompletePublications();

            for (HttpGraphQlTester recipient : List.of(fx.admin, fx.maya, fx.bob, fx.dan)) {
                Map<String, Object> upcoming =
                        single(notifications(recipient), "GameSeriesOccurrenceUpcomingNotification");
                assertThat(id(upcoming, "series")).isEqualTo(fx.seriesId);
                assertThat(upcoming.get("occurrenceDate")).isEqualTo(fx.date.toString());
                assertThat(link(upcoming, "occurrence").get("startInstant")).isEqualTo(fx.start.toString());
            }
            assertThat(typenames(notifications(fx.carol))).doesNotContain("GameSeriesOccurrenceUpcomingNotification");

            sendAllReminders(fx.start.minus(Duration.ofHours(1)));
            sendAllReminders(fx.start.minus(Duration.ofMinutes(50)));
            awaitNoIncompletePublications();

            for (HttpGraphQlTester recipient : List.of(fx.admin, fx.maya, fx.bob, fx.dan)) {
                Map<String, Object> reminder =
                        single(notifications(recipient), "GameSeriesOccurrenceReminderNotification");
                assertThat(link(reminder, "occurrence").get("isSkipped")).isEqualTo(false);
            }
            assertThat(typenames(notifications(fx.carol))).doesNotContain("GameSeriesOccurrenceReminderNotification");

            fx.bob
                    .document("""
                            mutation { leaveGroup(groupId: "%s") { __typename } }
                            """.formatted(fx.groupId))
                    .execute()
                    .path("leaveGroup.__typename")
                    .entity(String.class)
                    .isEqualTo("LeaveGroupResponse");
            Map<String, Object> kept = single(notifications(fx.bob), "GameSeriesOccurrenceReminderNotification");
            assertThat(kept.get("series")).isNull();
            assertThat(kept.get("occurrence")).isNull();
            assertThat(kept.get("occurrenceDate")).isEqualTo(fx.date.toString());
        }

        @Test
        void materialized_upcomingNotRepeated_reminderGoesToAttendees_evenAfterTheSeriesEnds() {
            GroupFixture fx = new GroupFixture("j-mat");
            fx.rsvp(fx.maya, "YES");
            fx.rsvp(fx.bob, "MAYBE");

            sendAllUpcoming(fx.start.minus(Duration.ofHours(20)));
            String gameId = fx.materialize();
            sendAllUpcoming(fx.start.minus(Duration.ofHours(19)));
            fx.admin
                    .document("""
                            mutation { endGameSeries(seriesId: %s) { __typename } }
                            """.formatted(fx.seriesId))
                    .execute()
                    .path("endGameSeries.__typename")
                    .entity(String.class)
                    .isEqualTo("EndGameSeriesResponse");
            sendAllReminders(fx.start.minus(Duration.ofHours(1)));
            awaitNoIncompletePublications();

            single(notifications(fx.bob), "GameSeriesOccurrenceUpcomingNotification");
            single(notifications(fx.maya), "GameSeriesOccurrenceUpcomingNotification");
            Map<String, Object> reminder = single(notifications(fx.maya), "GameSeriesOccurrenceReminderNotification");
            assertThat(link(link(reminder, "occurrence"), "materializedGame").get("id"))
                    .isEqualTo(gameId);
            assertThat(id(reminder, "game")).isEqualTo(gameId);
            for (HttpGraphQlTester other : List.of(fx.admin, fx.bob, fx.carol, fx.dan)) {
                assertThat(typenames(notifications(other))).doesNotContain("GameSeriesOccurrenceReminderNotification");
            }
        }

        @ParameterizedTest
        @CsvSource({"1, 2", "0, 1"})
        void movedAfterTheReminder_isRemindedAgain_onlyOnAnotherDay(int daysLater, int reminders) {
            GroupFixture fx = new GroupFixture("j-moved-" + daysLater);
            fx.rsvp(fx.maya, "YES");
            String gameId = fx.materialize();
            sendAllReminders(fx.start.minus(Duration.ofHours(1)));

            LocalDateTime moved = fx.date.plusDays(daysLater).atTime(12, 0);
            move(fx.admin, gameId, moved);
            Instant beforeTheNewStart = moved.minusHours(1).atZone(NEW_YORK).toInstant();
            sendAllReminders(beforeTheNewStart);
            sendAllReminders(beforeTheNewStart);

            assertThat(typenames(notifications(fx.maya)))
                    .filteredOn("GameSeriesOccurrenceReminderNotification"::equals)
                    .hasSize(reminders);
        }

        @Test
        void standingSweep_recreatesDerivedRowsInTheWindow() {
            GroupFixture fx = new GroupFixture("j-sweep");
            fx.maya
                    .document("""
                            mutation { upsertStandingRsvp(input: { seriesId: %s, defaultStatus: YES }) { __typename } }
                            """.formatted(fx.seriesId))
                    .execute()
                    .path("upsertStandingRsvp.__typename")
                    .entity(String.class)
                    .isEqualTo("UpsertStandingRsvpResponse");
            Long seriesId = Long.parseLong(fx.seriesId);
            assertThat(selectLong("SELECT count(*) FROM occurrence_rsvp WHERE series_id = ?", seriesId))
                    .isPositive();
            execute("DELETE FROM occurrence_rsvp WHERE series_id = ?", seriesId);

            new StandingRsvpMaterializationJob(gameSeriesService, standingRsvpService).execute(null);

            assertThat(selectLong(
                            "SELECT count(*) FROM occurrence_rsvp WHERE series_id = ? AND source = 'STANDING_DERIVED'",
                            seriesId))
                    .isPositive();
        }

        private void sendAllUpcoming(Instant now) {
            List<OccurrenceNotificationUnit> units = occurrenceNotificationService.findDueUpcoming(now);
            assertThat(units).as("due units at %s", now).isNotEmpty();
            units.forEach(unit -> occurrenceNotificationService.sendUpcoming(unit, now));
        }

        private void sendAllReminders(Instant now) {
            List<OccurrenceNotificationUnit> units = occurrenceNotificationService.findDueReminders(now);
            assertThat(units).as("due units at %s", now).isNotEmpty();
            units.forEach(unit -> occurrenceNotificationService.sendReminder(unit, now));
        }
    }

    @Nested
    class LeagueGameReminder {

        @Test
        void scheduledLeagueGame_remindsBothRostersOnce_notTheSchedulingAdmin() {
            HttpGraphQlTester admin = provisionedTester("j-lg-admin");
            Long leagueId = createLeague(admin, "Reminder League");
            Long seasonId = createSeason(admin, leagueId, null);
            HttpGraphQlTester rick = authenticatedTester("j-lg-rick");
            Long rickTeamId = provisionLeagueMemberAsCaptain(admin, rick, leagueId, seasonId, "Reds");
            HttpGraphQlTester morty = authenticatedTester("j-lg-morty");
            Long mortyTeamId = provisionLeagueMemberAsCaptain(admin, morty, leagueId, seasonId, "Blues");
            Instant start = Instant.now().plus(Duration.ofDays(3)).truncatedTo(ChronoUnit.MINUTES);
            Long gameId = createScheduledGame(admin, leagueId, seasonId, rickTeamId, mortyTeamId, start);

            Instant now = start.minus(Duration.ofMinutes(100));
            assertThat(leagueGameReminderService.findDueGameIds(now)).containsExactly(gameId);
            assertThat(leagueGameReminderService.remind(gameId, now)).isTrue();
            assertThat(leagueGameReminderService.remind(gameId, now.plus(Duration.ofMinutes(15))))
                    .isFalse();
            awaitNoIncompletePublications();

            for (HttpGraphQlTester player : List.of(rick, morty)) {
                assertThat(id(single(notifications(player), "GameReminderNotification"), "game"))
                        .isEqualTo(String.valueOf(gameId));
            }
            assertThat(typenames(notifications(admin))).doesNotContain("GameReminderNotification");
        }

        @Test
        void theReminderCannotBeWritten_theGameIsNotMarked_andTheNextRunSendsIt() {
            HttpGraphQlTester admin = provisionedTester("j-lgf-admin");
            Long leagueId = createLeague(admin, "Failed Reminder League");
            Long seasonId = createSeason(admin, leagueId, null);
            HttpGraphQlTester rick = authenticatedTester("j-lgf-rick");
            Long rickTeamId = provisionLeagueMemberAsCaptain(admin, rick, leagueId, seasonId, "Reds");
            Long otherTeamId = createLeagueTeam(admin, seasonId, "Blues");
            Instant start = Instant.now().plus(Duration.ofDays(3)).truncatedTo(ChronoUnit.MINUTES);
            Long gameId = createScheduledGame(admin, leagueId, seasonId, rickTeamId, otherTeamId, start);
            awaitNoIncompletePublications();
            Instant now = start.minus(Duration.ofMinutes(100));

            execute("ALTER TABLE notification ADD CONSTRAINT refuses_reminders CHECK (template <> 'GAME_REMINDER')");
            try {
                assertThatThrownBy(() -> leagueGameReminderService.remind(gameId, now))
                        .isInstanceOf(DataIntegrityViolationException.class);
            } finally {
                execute("ALTER TABLE notification DROP CONSTRAINT refuses_reminders");
            }
            assertThat(selectLong("SELECT count(*) FROM game_reminder_sent")).isZero();
            assertThat(typenames(notifications(rick))).doesNotContain("GameReminderNotification");

            assertThat(leagueGameReminderService.remind(gameId, now)).isTrue();
            awaitNoIncompletePublications();
            single(notifications(rick), "GameReminderNotification");
        }

        @Test
        void movedToAnotherDayAfterTheReminder_isRemindedAgain_once() {
            LocalDateTime planned = IN_THREE_DAYS.atTime(18, 0);
            LeagueGame game = leagueGame("j-lgm", planned);
            assertThat(remindAnHourBefore(game, planned)).isTrue();

            LocalDateTime moved = planned.plusDays(1);
            move(game.admin(), game.id(), moved);

            assertThat(remindAnHourBefore(game, moved)).isTrue();
            assertThat(remindAnHourBefore(game, moved)).isFalse();
            assertThat(remindersOf(game.player())).hasSize(2);
        }

        @Test
        void movedWithinTheDayAtThePlace_isNotRemindedAgain() {
            LocalDateTime planned = IN_THREE_DAYS.atTime(18, 0);
            LeagueGame game = leagueGame("j-lgd", planned);
            assertThat(remindAnHourBefore(game, planned)).isTrue();

            LocalDateTime moved = IN_THREE_DAYS.atTime(21, 0);
            move(game.admin(), game.id(), moved);

            assertThat(remindAnHourBefore(game, moved)).isFalse();
            assertThat(remindersOf(game.player())).hasSize(1);
        }

        @Test
        void movedBeforeAnyReminder_isRemindedOnce() {
            LocalDateTime planned = IN_THREE_DAYS.atTime(18, 0);
            LeagueGame game = leagueGame("j-lgb", planned);
            LocalDateTime moved = planned.plusDays(1);
            move(game.admin(), game.id(), moved);

            assertThat(remindAnHourBefore(game, moved)).isTrue();
            assertThat(remindAnHourBefore(game, moved)).isFalse();
            assertThat(remindersOf(game.player())).hasSize(1);
        }

        @Test
        void movedWhileTheReminderIsBeingSent_isRemindedBeforeTheNewTimeOnly() throws Exception {
            LocalDateTime planned = IN_THREE_DAYS.atTime(18, 0);
            LeagueGame game = leagueGame("j-lgw", planned);

            CompletableFuture<Boolean> reminded;
            try (GameRowLockGate gate = GameRowLockGate.holding(
                    transactionManager,
                    jdbcTemplate,
                    "the move",
                    () -> jdbcTemplate.update(
                            "UPDATE game SET start_date = start_date + interval '1 day' WHERE id = ?", game.id()))) {
                gate.hold();
                reminded = CompletableFuture.supplyAsync(() -> remindAnHourBefore(game, planned));
                gate.awaitWaiters(1);
            }

            assertThat(reminded.get(10, TimeUnit.SECONDS)).isFalse();
            assertThat(remindAnHourBefore(game, planned.plusDays(1))).isTrue();
        }

        private LeagueGame leagueGame(String prefix, LocalDateTime start) {
            HttpGraphQlTester admin = provisionedTester(prefix + "-admin");
            Long leagueId = createLeague(admin, prefix);
            Long seasonId = createSeason(admin, leagueId, null);
            HttpGraphQlTester player = authenticatedTester(prefix + "-player");
            Long teamId = provisionLeagueMemberAsCaptain(admin, player, leagueId, seasonId, "Reds");
            Long otherTeamId = createLeagueTeam(admin, seasonId, "Blues");
            Long gameId = createScheduledGame(
                    admin,
                    leagueId,
                    seasonId,
                    teamId,
                    otherTeamId,
                    start.atZone(NEW_YORK).toInstant());
            return new LeagueGame(admin, player, gameId);
        }

        private boolean remindAnHourBefore(LeagueGame game, LocalDateTime start) {
            return leagueGameReminderService.remind(
                    game.id(), start.minusHours(1).atZone(NEW_YORK).toInstant());
        }

        private List<String> remindersOf(HttpGraphQlTester player) {
            return typenames(notifications(player)).stream()
                    .filter("GameReminderNotification"::equals)
                    .toList();
        }

        private record LeagueGame(HttpGraphQlTester admin, HttpGraphQlTester player, Long id) {}
    }

    private static void move(HttpGraphQlTester mover, Object gameId, LocalDateTime localStart) {
        mover.document("mutation { updateGame(input: { id: %s, localStart: \"%s\" }) { __typename } }"
                        .formatted(gameId, localStart))
                .execute()
                .path("updateGame.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameResponse");
    }

    private final class GroupFixture {
        final HttpGraphQlTester admin;
        final HttpGraphQlTester maya;
        final HttpGraphQlTester bob;
        final HttpGraphQlTester carol;
        final HttpGraphQlTester dan;
        final String groupId;
        final String seriesId;
        final LocalDate date;
        final Instant start;

        GroupFixture(String prefix) {
            admin = provisionedTester(prefix + "-admin");
            maya = provisionedTester(prefix + "-maya");
            bob = provisionedTester(prefix + "-bob");
            carol = provisionedTester(prefix + "-carol");
            dan = provisionedTester(prefix + "-dan");
            groupId = admin.document("""
                            mutation {
                              createGroup(input: { name: "%s Group", timezone: "America/New_York" }) {
                                ... on CreateGroupResponse { group { id } }
                              }
                            }
                            """.formatted(prefix))
                    .execute()
                    .path("createGroup.group.id")
                    .entity(String.class)
                    .get();
            for (HttpGraphQlTester member : List.of(maya, bob, carol, dan)) {
                admin.document("""
                                mutation {
                                  addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) { __typename }
                                }
                                """.formatted(groupId, getCurrentUserId(member)))
                        .execute()
                        .path("addGroupMember.__typename")
                        .entity(String.class)
                        .isEqualTo("AddGroupMemberResponse");
            }
            ZonedDateTime anchor =
                    ZonedDateTime.now(NEW_YORK).plusDays(3).withSecond(0).withNano(0);
            date = anchor.toLocalDate();
            start = anchor.toInstant();
            seriesId = admin.document(
                            """
                            mutation {
                              createGameSeries(input: {
                                groupId: %s, recurrence: {}, dtstart: "%s", durationMinutes: 60,
                                gameDefaults: { tennis: { format: SINGLES, bestOf: 3 } }
                              }) {
                                ... on CreateGameSeriesResponse { series { id } }
                              }
                            }
                            """.formatted(groupId, anchor.minusWeeks(2).toLocalDateTime()))
                    .execute()
                    .path("createGameSeries.series.id")
                    .entity(String.class)
                    .get();
        }

        void rsvp(HttpGraphQlTester tester, String answer) {
            tester.document("""
                            mutation {
                              upsertOccurrenceRsvp(input: { seriesId: %s, occurrenceDate: "%s", answer: %s }) {
                                ... on UpsertOccurrenceRsvpResponse { rsvp { status } }
                              }
                            }
                            """.formatted(seriesId, date, answer))
                    .execute()
                    .path("upsertOccurrenceRsvp.rsvp.status")
                    .entity(String.class)
                    .isEqualTo(answer);
        }

        String materialize() {
            return admin.document("""
                            mutation {
                              createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                                ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                              }
                            }
                            """.formatted(seriesId, date))
                    .execute()
                    .path("createGameFromSeriesOccurrence.game.id")
                    .entity(String.class)
                    .get();
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> notifications(HttpGraphQlTester tester) {
        return (List<Map<String, Object>>) (List<?>) tester.document(NOTIFICATIONS_QUERY)
                .execute()
                .path("notifications.edges[*].node")
                .entityList(Map.class)
                .get();
    }

    private static List<String> typenames(List<Map<String, Object>> notifications) {
        return notifications.stream().map(n -> (String) n.get("__typename")).toList();
    }

    private static Map<String, Object> single(List<Map<String, Object>> notifications, String typename) {
        List<Map<String, Object>> matches = notifications.stream()
                .filter(n -> typename.equals(n.get("__typename")))
                .toList();
        assertThat(matches).as("%s notifications", typename).hasSize(1);
        return matches.getFirst();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> link(Map<String, Object> source, String field) {
        Map<String, Object> target = (Map<String, Object>) source.get(field);
        assertThat(target).as("link %s", field).isNotNull();
        return target;
    }

    private static String id(Map<String, Object> notification, String field) {
        return (String) link(notification, field).get("id");
    }

    private void awaitNoIncompletePublications() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(
                                selectLong("SELECT count(*) FROM event_publication WHERE completion_date IS NULL"))
                        .isZero());
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private Long createLeague(HttpGraphQlTester admin, String name) {
        String orgId = admin.document("""
                        mutation { createOrganization(input: { name: "%s Org" }) {
                          ... on CreateOrganizationResponse { organization { id } }
                        } }
                        """.formatted(name))
                .execute()
                .path("createOrganization.organization.id")
                .entity(String.class)
                .get();
        return Long.parseLong(admin.document("""
                        mutation { createLeague(input: {
                          organizationId: %s, name: "%s",
                          visibility: PUBLIC, timezone: "America/New_York",
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) {
                          ... on CreateLeagueResponse { league { id } }
                        } }
                        """.formatted(orgId, name))
                .execute()
                .path("createLeague.league.id")
                .entity(String.class)
                .get());
    }

    private Long createSeason(HttpGraphQlTester admin, Long leagueId, LocalDate endDate) {
        String endDateArg = endDate == null ? "" : ", endDate: \"" + endDate + "\"";
        return Long.parseLong(admin.document("""
                        mutation { createSeason(input: { leagueId: %d, name: "2026"%s }) {
                          ... on CreateSeasonResponse { season { id } }
                        } }
                        """.formatted(leagueId, endDateArg))
                .execute()
                .path("createSeason.season.id")
                .entity(String.class)
                .get());
    }

    private Long createLeagueTeam(HttpGraphQlTester admin, Long seasonId, String name) {
        return Long.parseLong(admin.document("""
                        mutation { createLeagueTeam(input: { seasonId: "%d", name: "%s" }) {
                          ... on CreateLeagueTeamResponse { team { id } }
                        } }
                        """.formatted(seasonId, name))
                .execute()
                .path("createLeagueTeam.team.id")
                .entity(String.class)
                .get());
    }

    private Long createScheduledGame(
            HttpGraphQlTester admin, Long leagueId, Long seasonId, Long homeTeamId, Long awayTeamId, Instant start) {
        return Long.parseLong(admin.document("""
                        mutation { createScheduledGame(input: {
                          leagueId: "%d", seasonId: "%d",
                          homeTeamId: "%d", awayTeamId: "%d",
                          localStart: "%s"
                        }) {
                          ... on CreateScheduledGameResponse { game { id } }
                        } }
                        """.formatted(
                                leagueId, seasonId, homeTeamId, awayTeamId, LeagueTestFixtures.newYorkClockTime(start)))
                .execute()
                .path("createScheduledGame.game.id")
                .entity(String.class)
                .get());
    }

    private String sendInvitation(HttpGraphQlTester admin, Long leagueId, Long userId) {
        return admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { leagueId: %d },
                          recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(leagueId, userId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
    }

    private void acceptInvitation(HttpGraphQlTester member, String invitationId) {
        member.document("""
                        mutation { acceptInvitation(input: { invitationId: %s }) { __typename } }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("AcceptInvitationResponse");
    }

    private Long provisionLeagueMemberAsCaptain(
            HttpGraphQlTester admin, HttpGraphQlTester member, Long leagueId, Long seasonId, String teamName) {
        provisionUser(member);
        Long memberUserId = getCurrentUserId(member);
        acceptInvitation(member, sendInvitation(admin, leagueId, memberUserId));
        Long leaguePlayerId =
                selectLong("SELECT id FROM league_player WHERE league_id = ? AND user_id = ?", leagueId, memberUserId);

        Long teamId = createLeagueTeam(admin, seasonId, teamName);
        admin.document("""
                        mutation { addLeaguePlayerToTeam(input: { teamId: "%d", playerId: "%d" }) { __typename } }
                        """.formatted(teamId, leaguePlayerId))
                .execute()
                .path("addLeaguePlayerToTeam.__typename")
                .entity(String.class)
                .isEqualTo("AddLeaguePlayerToTeamResponse");
        admin.document("""
                        mutation { setLeagueTeamCaptain(input: { teamId: "%d", captainUserId: "%d" }) {
                          __typename
                        } }
                        """.formatted(teamId, memberUserId))
                .execute()
                .path("setLeagueTeamCaptain.__typename")
                .entity(String.class)
                .isEqualTo("SetLeagueTeamCaptainResponse");
        return teamId;
    }

    private Long selectLong(String sql, Long... params) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement(sql)) {
                bind(stmt, params);
                try (var rs = stmt.executeQuery()) {
                    List<Long> values = new ArrayList<>();
                    while (rs.next()) {
                        values.add(rs.getLong(1));
                    }
                    assertThat(values).as(sql).hasSize(1);
                    return values.getFirst();
                }
            }
        });
    }

    private String selectString(String sql, Long param) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement(sql)) {
                bind(stmt, param);
                try (var rs = stmt.executeQuery()) {
                    assertThat(rs.next()).as(sql).isTrue();
                    return rs.getString(1);
                }
            }
        });
    }

    private void execute(String sql, Long... params) {
        runInSession(conn -> {
            try (var stmt = conn.prepareStatement(sql)) {
                bind(stmt, params);
                return stmt.executeUpdate();
            }
        });
    }

    private static void bind(PreparedStatement stmt, Long... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            stmt.setLong(i + 1, params[i]);
        }
    }

    @FunctionalInterface
    private interface SqlWork<T> {
        T run(Connection conn) throws SQLException;
    }

    private <T> T runInSession(SqlWork<T> work) {
        try (StatelessSession session = emf.unwrap(SessionFactory.class).openStatelessSession()) {
            AtomicReference<T> result = new AtomicReference<>();
            session.doWork(conn -> result.set(work.run(conn)));
            return result.get();
        }
    }
}
