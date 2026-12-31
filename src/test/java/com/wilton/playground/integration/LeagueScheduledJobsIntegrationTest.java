package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.service.GameReminders;
import com.wilton.playground.league.competition.service.SeasonService;
import com.wilton.playground.league.job.SeasonAutoTransitionJob;
import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.awaitility.Awaitility;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.TriggerKey;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeagueScheduledJobsIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static final String NOTIFICATIONS_QUERY = """
            query {
              notifications(first: 50) { edges { node {
                __typename
                ... on SeasonStatusChangedNotification { season { id } previousStatus newStatus }
                ... on GameQuestionNotification { game { id } }
                ... on GameReminderNotification { game { id } }
              } } }
            }
            """;

    @Autowired
    private EntityManagerFactory emf;

    @Autowired
    private SeasonService seasonService;

    @Autowired
    private GameReminders gameReminders;

    @Autowired
    private Scheduler scheduler;

    @Test
    void theTriggersAreRegistered() throws SchedulerException {
        for (String trigger :
                List.of("afterCommitRetryTrigger", "seasonAutoTransitionTrigger", "gameReminderTrigger")) {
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
                            mutation { setSeasonStatus(input: { seasonId: %d, status: ACTIVE }) { __typename } }
                            """.formatted(seasonId))
                    .execute()
                    .path("setSeasonStatus.__typename")
                    .entity(String.class)
                    .isEqualTo("RefusedError");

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
    class LeagueGameReminder {

        @Test
        void whoHasNotAnswered_isAskedAndRemindedOnce_butNotWhoCannotCome_norTheSchedulingAdmin() {
            HttpGraphQlTester admin = provisionedTester("j-lg-admin");
            Long leagueId = createLeague(admin, "Reminder League");
            Long seasonId = createSeason(admin, leagueId, null);
            HttpGraphQlTester rick = authenticatedTester("j-lg-rick");
            Long rickTeamId = provisionLeagueMemberAsCaptain(admin, rick, leagueId, seasonId, "Reds");
            HttpGraphQlTester morty = authenticatedTester("j-lg-morty");
            Long mortyTeamId = provisionLeagueMemberAsCaptain(admin, morty, leagueId, seasonId, "Blues");
            Instant start = Instant.now().plus(Duration.ofDays(5)).truncatedTo(ChronoUnit.MINUTES);
            Long gameId = createScheduledGame(admin, seasonId, rickTeamId, mortyTeamId, start);
            rosters.sayOut(getCurrentUserId(morty), gameId);

            for (int days : List.of(3, 1)) {
                Instant now = start.minus(Duration.ofDays(days));
                assertThat(gameReminders.findDueGameIds(now)).containsExactly(gameId);
                assertThat(gameReminders.askAndRemind(gameId, now)).isTrue();
                assertThat(gameReminders.askAndRemind(gameId, now)).isFalse();
            }
            awaitNoIncompletePublications();

            for (String kind : List.of("GameQuestionNotification", "GameReminderNotification")) {
                assertThat(id(single(notifications(rick), kind), "game")).isEqualTo(String.valueOf(gameId));
                assertThat(typenames(notifications(morty))).doesNotContain(kind);
                assertThat(typenames(notifications(admin))).doesNotContain(kind);
            }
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
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        return Long.parseLong(fixtures.createLeague(fixtures.createOrganization(name + " Org"), name, "PUBLIC"));
    }

    private Long createSeason(HttpGraphQlTester admin, Long leagueId, LocalDate endDate) {
        String endDateArg = endDate == null ? "" : ", endDate: \"" + endDate + "\"";
        return Long.parseLong(admin.document("""
                        mutation { createSeason(input: { requestId: "%s", leagueId: %d, name: "2026"%s }) {
                          ... on CreateSeasonResponse { season { id } }
                        } }
                        """.formatted(UUID.randomUUID(), leagueId, endDateArg))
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
            HttpGraphQlTester admin, Long seasonId, Long homeTeamId, Long awayTeamId, Instant start) {
        return Long.parseLong(admin.document(
                        """
                        mutation { createScheduledGame(input: {
                          seasonId: "%d",
                          homeTeamId: "%d", awayTeamId: "%d",
                          localStart: "%s"
                        }) {
                          ... on CreateScheduledGameResponse { game { id } }
                        } }
                        """.formatted(seasonId, homeTeamId, awayTeamId, LeagueTestFixtures.newYorkClockTime(start)))
                .execute()
                .path("createScheduledGame.game.id")
                .entity(String.class)
                .get());
    }

    private String sendInvitation(HttpGraphQlTester admin, Long leagueId, Long userId) {
        return MemberTestFixtures.invite(admin, "leagueId", leagueId.toString(), userId);
    }

    private void acceptInvitation(HttpGraphQlTester member, String invitationId) {
        MemberTestFixtures.does(member, MemberTestFixtures.accept(invitationId));
    }

    private Long provisionLeagueMemberAsCaptain(
            HttpGraphQlTester admin, HttpGraphQlTester member, Long leagueId, Long seasonId, String teamName) {
        provisionUser(member);
        Long memberUserId = getCurrentUserId(member);
        acceptInvitation(member, sendInvitation(admin, leagueId, memberUserId));

        Long teamId = createLeagueTeam(admin, seasonId, teamName);
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin);
        leagues.rosterAndCaptain(teamId.toString(), leagues.memberId(leagueId.toString(), memberUserId), memberUserId);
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
