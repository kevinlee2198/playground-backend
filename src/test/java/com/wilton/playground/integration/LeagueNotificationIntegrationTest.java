package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.awaitility.Awaitility;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import reactor.core.Disposable;
import reactor.core.Disposables;

/**
 * PR 11 notification fan-out end to end: league events → {@code LeagueNotificationFanoutListener} →
 * {@code notification} rows → the typed {@code notifications} query with resolved links. Each
 * scenario waits for every event publication to complete before asserting, which both lets the
 * async listeners finish and makes "nobody else was notified" assertions meaningful.
 */
class LeagueNotificationIntegrationTest extends AbstractIntegrationTest {

    private static final String NOTIFICATIONS_QUERY = """
            query {
              notifications(first: 50) { edges { node {
                __typename
                ... on InvitationReceivedNotification { invitation { id } inviter { id } }
                ... on InvitationAcceptedNotification { invitation { id } acceptedBy { id } }
                ... on LeagueMemberAddedNotification { league { id } leagueName addedBy { id } }
                ... on LeagueMemberRemovedNotification { league { id } leagueName removedBy { id } }
                ... on GroupMemberAddedNotification { group { id } addedBy { id } }
                ... on GameScheduledNotification { game { id } }
                ... on RsvpWaitlistPromotedNotification { series { id } occurrenceDate game { id } }
                ... on GameIssueReportedNotification { game { id } reporter { id } concernType note }
                ... on GameResultReportedNotification { game { id } reporter { id } }
                ... on GameResultConfirmedNotification { game { id } confirmedBy { id } }
                ... on GameResultDisputedNotification { game { id } note }
                ... on GameResultVoidedNotification { game { id } reason }
              } } }
            }
            """;

    /** Time for the WebSocket handshake, connection_init and subscription registration to complete. */
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    /** Subscribers that each start with two buffered notifications replayed at once. */
    private static final int SESSIONS = 20;

    @Autowired
    private EntityManagerFactory emf;

    @Test
    void inviteAccepted_notifiesInviteeOfInvitationAndMembership_andInviterOfAcceptance() {
        HttpGraphQlTester admin = provisionedTester("n-invite-admin");
        Long adminId = getCurrentUserId(admin);
        Long leagueId = createLeague(admin, "Invite League");
        HttpGraphQlTester member = provisionedTester("n-invite-member");
        Long memberId = getCurrentUserId(member);

        String invitationId = sendInvitation(admin, leagueId, memberId);
        acceptInvitation(member, invitationId);
        awaitNoIncompletePublications();

        List<Map<String, Object>> memberNotifications = notifications(member);
        assertThat(typenames(memberNotifications))
                .containsExactlyInAnyOrder("InvitationReceivedNotification", "LeagueMemberAddedNotification");
        Map<String, Object> received = single(memberNotifications, "InvitationReceivedNotification");
        assertThat(id(received, "invitation")).isEqualTo(invitationId);
        assertThat(id(received, "inviter")).isEqualTo(String.valueOf(adminId));
        Map<String, Object> added = single(memberNotifications, "LeagueMemberAddedNotification");
        assertThat(id(added, "league")).isEqualTo(String.valueOf(leagueId));
        assertThat(added.get("leagueName")).isEqualTo("Invite League");
        assertThat(id(added, "addedBy")).isEqualTo(String.valueOf(adminId));

        List<Map<String, Object>> adminNotifications = notifications(admin);
        assertThat(typenames(adminNotifications)).containsExactly("InvitationAcceptedNotification");
        Map<String, Object> accepted = adminNotifications.getFirst();
        assertThat(id(accepted, "invitation")).isEqualTo(invitationId);
        assertThat(id(accepted, "acceptedBy")).isEqualTo(String.valueOf(memberId));
    }

    @Test
    void removedMemberIsNotified_butLeavingMemberIsNot() {
        HttpGraphQlTester admin = provisionedTester("n-remove-admin");
        Long adminId = getCurrentUserId(admin);
        Long leagueId = createLeague(admin, "Remove League", "UNLISTED");
        HttpGraphQlTester removed = provisionedTester("n-removed");
        Long removedId = getCurrentUserId(removed);
        HttpGraphQlTester leaver = provisionedTester("n-leaver");
        Long leaverId = getCurrentUserId(leaver);
        acceptInvitation(removed, sendInvitation(admin, leagueId, removedId));
        acceptInvitation(leaver, sendInvitation(admin, leagueId, leaverId));

        admin.document("""
                        mutation { removeLeagueMember(input: { leagueId: "%d", userId: "%d" }) { __typename } }
                        """.formatted(leagueId, removedId))
                .execute()
                .path("removeLeagueMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveLeagueMemberResponse");
        leaver.document("""
                        mutation { leaveLeague(leagueId: "%d") { __typename } }
                        """.formatted(leagueId))
                .execute()
                .path("leaveLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeaveLeagueResponse");
        awaitNoIncompletePublications();

        // A removed member can no longer open the UNLISTED league — neither from the removal nor from
        // the earlier "added" notification — but both still name it.
        List<Map<String, Object>> removedNotifications = notifications(removed);
        Map<String, Object> removal = single(removedNotifications, "LeagueMemberRemovedNotification");
        assertThat(removal.get("league")).isNull();
        assertThat(removal.get("leagueName")).isEqualTo("Remove League");
        assertThat(id(removal, "removedBy")).isEqualTo(String.valueOf(adminId));
        Map<String, Object> earlierAdd = single(removedNotifications, "LeagueMemberAddedNotification");
        assertThat(earlierAdd.get("league")).isNull();
        assertThat(earlierAdd.get("leagueName")).isEqualTo("Remove League");

        assertThat(typenames(notifications(leaver))).doesNotContain("LeagueMemberRemovedNotification");
        assertThat(typenames(notifications(admin)))
                .containsExactly("InvitationAcceptedNotification", "InvitationAcceptedNotification");
    }

    // A WebSocket session keeps one principal from connection_init; its memoised roles must not
    // outlive a single query or a single subscription event.

    @Test
    void webSocketQuery_afterRemoval_seesCurrentRoles() {
        HttpGraphQlTester admin = provisionedTester("n-ws-query-admin");
        Long leagueId = createLeague(admin, "WS Query League", "UNLISTED");
        HttpGraphQlTester member = provisionedTester("n-ws-query-member");
        Long memberId = getCurrentUserId(member);
        acceptInvitation(member, sendInvitation(admin, leagueId, memberId));

        WebSocketGraphQlTester memberWs = authenticatedWsTester("n-ws-query-member");
        String leagueQuery = """
                query { league(idOrSlug: "%d") { id } }
                """.formatted(leagueId);
        memberWs.document(leagueQuery)
                .execute()
                .path("league.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(leagueId));

        removeLeagueMember(admin, leagueId, memberId);

        memberWs.document(leagueQuery).execute().path("league").valueIsNull();
    }

    @Test
    void liveNotificationPush_afterRemoval_seesCurrentRoles() throws InterruptedException {
        HttpGraphQlTester admin = provisionedTester("n-ws-push-admin");
        Long leagueId = createLeague(admin, "WS Push League", "UNLISTED");
        HttpGraphQlTester member = provisionedTester("n-ws-push-member");
        Long memberId = getCurrentUserId(member);

        WebSocketGraphQlTester memberWs = authenticatedWsTester("n-ws-push-member");
        List<Map<String, Object>> pushes = new CopyOnWriteArrayList<>();
        Disposable subscription = memberWs.document("""
                        subscription { notificationEvents { notification {
                          __typename
                          ... on LeagueMemberAddedNotification { league { id } leagueName }
                          ... on LeagueMemberRemovedNotification { league { id } leagueName }
                        } } }
                        """)
                .executeSubscription()
                .toFlux()
                .map(response -> response.path("notificationEvents.notification")
                        .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                        .get())
                .subscribe(pushes::add);
        Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

        // The "added" push resolves the league while the viewer is a member, loading their roles.
        acceptInvitation(member, sendInvitation(admin, leagueId, memberId));
        Map<String, Object> added = awaitPush(pushes, "LeagueMemberAddedNotification");
        assertThat(id(added, "league")).isEqualTo(String.valueOf(leagueId));

        removeLeagueMember(admin, leagueId, memberId);
        Map<String, Object> removal = awaitPush(pushes, "LeagueMemberRemovedNotification");
        subscription.dispose();

        assertThat(removal.get("league")).isNull();
        assertThat(removal.get("leagueName")).isEqualTo("WS Push League");
    }

    @Test
    void liveNotificationPush_afterAnotherOperationOnTheConnection_seesCurrentRoles() throws InterruptedException {
        HttpGraphQlTester admin = provisionedTester("n-ws-shared-admin");
        String orgId = createOrganization(admin, "WS Shared Org");
        Long unlistedId = createLeague(admin, orgId, "WS Unlisted League", "UNLISTED");
        Long publicId = createLeague(admin, orgId, "WS Public League", "PUBLIC");
        HttpGraphQlTester member = provisionedTester("n-ws-shared-member");
        Long memberId = getCurrentUserId(member);
        acceptInvitation(member, sendInvitation(admin, unlistedId, memberId));

        // Organization.leagues takes @AuthenticationPrincipal, so this pins the SecurityContext side.
        WebSocketGraphQlTester memberWs = authenticatedWsTester("n-ws-shared-member");
        List<Map<String, Object>> pushes = new CopyOnWriteArrayList<>();
        Disposable subscription = memberWs.document("""
                        subscription { notificationEvents { notification {
                          __typename
                          ... on LeagueMemberAddedNotification {
                            league { id organization { leagues(first: 10) { edges { node { id } } } } }
                          }
                        } } }
                        """)
                .executeSubscription()
                .toFlux()
                .map(response -> response.path("notificationEvents.notification")
                        .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                        .get())
                .subscribe(pushes::add);
        Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

        // A second operation on the same connection loads the member's roles while they still
        // belong to the UNLISTED league.
        memberWs.document("""
                        query { organization(idOrSlug: "%s") { leagues(first: 10) { edges { node { id } } } } }
                        """.formatted(orgId))
                .execute()
                .path("organization.leagues.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(String.valueOf(publicId), String.valueOf(unlistedId));

        removeLeagueMember(admin, unlistedId, memberId);
        acceptInvitation(member, sendInvitation(admin, publicId, memberId));
        // The UNLISTED league's own "added" push may also arrive on this subscription; skip it.
        Map<String, Object> added = awaitPush(
                pushes,
                push -> "LeagueMemberAddedNotification".equals(push.get("__typename"))
                        && push.get("league") instanceof Map<?, ?> league
                        && String.valueOf(publicId).equals(league.get("id")));
        subscription.dispose();

        assertThat(organizationLeagueIds(added)).containsExactly(String.valueOf(publicId));
    }

    @Test
    void captainReports_onlyOpposingCaptainNotified_thenConfirm_notifiesRostersAndAdminsOnce() {
        HttpGraphQlTester admin = provisionedTester("n-result-admin");
        Long leagueId = createLeague(admin, "Result League");
        Long seasonId = createSeason(admin, leagueId);
        HttpGraphQlTester rick = authenticatedTester("n-rick");
        Long rickTeamId = provisionLeagueMemberAsCaptain(admin, rick, leagueId, seasonId, "Reds");
        Long rickId = getCurrentUserId(rick);
        HttpGraphQlTester morty = authenticatedTester("n-morty");
        Long mortyTeamId = provisionLeagueMemberAsCaptain(admin, morty, leagueId, seasonId, "Blues");
        Long mortyId = getCurrentUserId(morty);
        // Rick is both on a roster and a league admin: the confirmation must reach him once.
        admin.document("""
                        mutation { promoteToLeagueAdmin(input: { leagueId: "%d", userId: "%d" }) { __typename } }
                        """.formatted(leagueId, rickId))
                .execute()
                .path("promoteToLeagueAdmin.__typename")
                .entity(String.class)
                .isEqualTo("PromoteToLeagueAdminResponse");

        Long gameId = createScheduledGame(admin, leagueId, seasonId, rickTeamId, mortyTeamId);
        awaitNoIncompletePublications();
        // #8 reaches both rosters, not the scheduling admin.
        assertThat(id(single(notifications(rick), "GameScheduledNotification"), "game"))
                .isEqualTo(String.valueOf(gameId));
        assertThat(id(single(notifications(morty), "GameScheduledNotification"), "game"))
                .isEqualTo(String.valueOf(gameId));
        assertThat(typenames(notifications(admin))).doesNotContain("GameScheduledNotification");

        reportWithScore(rick, gameId);
        awaitNoIncompletePublications();
        Map<String, Object> reported = single(notifications(morty), "GameResultReportedNotification");
        assertThat(id(reported, "game")).isEqualTo(String.valueOf(gameId));
        assertThat(id(reported, "reporter")).isEqualTo(String.valueOf(rickId));
        assertThat(typenames(notifications(rick))).doesNotContain("GameResultReportedNotification");
        assertThat(typenames(notifications(admin))).doesNotContain("GameResultReportedNotification");

        morty.document("""
                        mutation { confirmGameResult(input: { gameId: "%d" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");
        awaitNoIncompletePublications();
        for (HttpGraphQlTester recipient : List.of(rick, admin)) {
            Map<String, Object> confirmed = single(notifications(recipient), "GameResultConfirmedNotification");
            assertThat(id(confirmed, "game")).isEqualTo(String.valueOf(gameId));
            assertThat(id(confirmed, "confirmedBy")).isEqualTo(String.valueOf(mortyId));
        }
        assertThat(typenames(notifications(morty))).doesNotContain("GameResultConfirmedNotification");
    }

    @Test
    void notificationEventsSubscriber_receivesDisputedAndVoided_withResolvedTypename() throws InterruptedException {
        // Subscribe before the captains get any notification, so no event is published before the subscription exists.
        HttpGraphQlTester rick = provisionedTester("n-sub-rick");
        HttpGraphQlTester morty = provisionedTester("n-sub-morty");
        List<Map<String, Object>> reporterPushes = subscribeToResultNotifications("n-sub-rick");
        List<Map<String, Object>> captainPushes = subscribeToResultNotifications("n-sub-morty");
        DisputeScenario s = disputeScenario("n-sub", rick, morty);

        reportWithScore(s.rick(), s.gameId());
        dispute(s.morty(), s.gameId(), "wrong score");
        Map<String, Object> disputed = awaitPush(reporterPushes, "GameResultDisputedNotification");
        assertThat(disputed.get("note")).isEqualTo("wrong score");
        assertThat(id(disputed, "disputedBy")).isEqualTo(String.valueOf(s.mortyId()));

        reportWithScore(s.rick(), s.gameId());
        confirm(s.morty(), s.gameId());
        voidResult(s.admin(), s.gameId(), "bad data");
        Map<String, Object> voided = awaitPush(captainPushes, "GameResultVoidedNotification");
        assertThat(voided.get("reason")).isEqualTo("bad data");
        assertThat(id(voided, "voidedBy")).isEqualTo(String.valueOf(s.adminId()));
        assertThat(awaitPush(reporterPushes, "GameResultVoidedNotification").get("reason"))
                .isEqualTo("bad data");
    }

    @Test
    void notificationEventsSubscriber_receivesLeagueArchived_withResolvedTypename() throws InterruptedException {
        HttpGraphQlTester admin = provisionedTester("n-archive-admin");
        Long adminId = getCurrentUserId(admin);
        Long leagueId = createLeague(admin, "Archive League");
        HttpGraphQlTester member = provisionedTester("n-archive-member");
        // Subscribe before the member gets any notification, and let each setup push land before the next
        // action: events published with no subscriber are replayed together on connect, and two events in
        // flight on one subscription at once can be dropped or close the session.
        List<Map<String, Object>> pushes = new CopyOnWriteArrayList<>();
        Disposable subscription = authenticatedWsTester("n-archive-member")
                .document("""
                        subscription { notificationEvents { notification {
                          __typename
                          ... on LeagueArchivedNotification { leagueName cancelledGameCount archivedBy { id } }
                        } } }
                        """)
                .executeSubscription()
                .toFlux()
                .map(response -> response.path("notificationEvents.notification")
                        .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                        .get())
                .subscribe(pushes::add);
        Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);
        String invitationId = sendInvitation(admin, leagueId, getCurrentUserId(member));
        awaitPush(pushes, "InvitationReceivedNotification");
        acceptInvitation(member, invitationId);
        awaitPush(pushes, "LeagueMemberAddedNotification");

        admin.document("mutation { archiveLeague(leagueId: \"%d\") { __typename } }".formatted(leagueId))
                .execute()
                .path("archiveLeague.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveLeagueResponse");
        Map<String, Object> archived = awaitPush(pushes, "LeagueArchivedNotification");
        subscription.dispose();

        assertThat(archived.get("leagueName")).isEqualTo("Archive League");
        assertThat(archived.get("cancelledGameCount")).isEqualTo(0);
        assertThat(id(archived, "archivedBy")).isEqualTo(String.valueOf(adminId));
    }

    @Test
    void notificationEventsSubscribers_eachWithTwoBufferedNotifications_allReceiveBoth() {
        // Every member is notified twice before subscribing; both are replayed together on connect, so
        // each subscription starts with two events in flight at once.
        HttpGraphQlTester admin = provisionedTester("n-burst-admin");
        for (int i = 0; i < SESSIONS; i++) {
            // A league each: sendInvitations allows only 10 per inviter and league per hour.
            Long leagueId = createLeague(admin, "Burst League " + i);
            HttpGraphQlTester member = provisionedTester("n-burst-member-" + i);
            acceptInvitation(member, sendInvitation(admin, leagueId, getCurrentUserId(member)));
        }
        awaitNoIncompletePublications();

        Map<Integer, List<String>> received = new TreeMap<>();
        Disposable.Composite subscriptions = Disposables.composite();
        for (int i = 0; i < SESSIONS; i++) {
            List<String> typenames = new CopyOnWriteArrayList<>();
            received.put(i, typenames);
            subscriptions.add(authenticatedWsTester("n-burst-member-" + i)
                    .document("subscription { notificationEvents { notification { __typename } } }")
                    .executeSubscription()
                    .toFlux()
                    .map(response -> response.path("notificationEvents.notification.__typename")
                            .entity(String.class)
                            .get())
                    .subscribe(typenames::add));
        }

        Awaitility.await()
                .atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(received.entrySet().stream()
                                .filter(session -> session.getValue().size() < 2)
                                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)))
                        .as("sessions missing a push (index -> typenames received)")
                        .isEmpty());
        subscriptions.dispose();
        received.forEach((index, typenames) -> assertThat(typenames)
                .as("session %d", index)
                .containsExactlyInAnyOrder("InvitationReceivedNotification", "LeagueMemberAddedNotification"));
    }

    @Test
    void dispute_reporterBlockedDisputer_notificationDelivered_noteNull() {
        DisputeScenario s = disputeScenario("n-blk-a");
        blockUser(s.rick(), s.mortyId());
        reportWithScore(s.rick(), s.gameId());

        dispute(s.morty(), s.gameId(), "wrong score");
        awaitNoIncompletePublications();

        Map<String, Object> disputed = single(notifications(s.rick()), "GameResultDisputedNotification");
        assertThat(disputed.get("note")).isNull();
    }

    @Test
    void dispute_disputerBlockedReporter_noteNull() {
        DisputeScenario s = disputeScenario("n-blk-b");
        blockUser(s.morty(), s.rickId());
        reportWithScore(s.rick(), s.gameId());

        dispute(s.morty(), s.gameId(), "wrong score");
        awaitNoIncompletePublications();

        Map<String, Object> disputed = single(notifications(s.rick()), "GameResultDisputedNotification");
        assertThat(disputed.get("note")).isNull();
    }

    @Test
    void dispute_noBlock_noteDelivered() {
        DisputeScenario s = disputeScenario("n-blk-c");
        reportWithScore(s.rick(), s.gameId());

        dispute(s.morty(), s.gameId(), "wrong score");
        awaitNoIncompletePublications();

        Map<String, Object> disputed = single(notifications(s.rick()), "GameResultDisputedNotification");
        assertThat(disputed.get("note")).isEqualTo("wrong score");
    }

    @Test
    void dispute_adminRecipientNotBlocked_seesNote_whileBlockedReporterDoesNot() {
        DisputeScenario s = disputeScenario("n-blk-d");
        blockUser(s.rick(), s.mortyId());
        reportWithScore(s.rick(), s.gameId());

        dispute(s.morty(), s.gameId(), "wrong score");
        awaitNoIncompletePublications();

        assertThat(single(notifications(s.rick()), "GameResultDisputedNotification")
                        .get("note"))
                .isNull();
        assertThat(single(notifications(s.admin()), "GameResultDisputedNotification")
                        .get("note"))
                .isEqualTo("wrong score");
    }

    @Test
    void adminReports_bothCaptainsNotified() {
        HttpGraphQlTester admin = provisionedTester("n-admin-report-admin");
        Long adminId = getCurrentUserId(admin);
        Long leagueId = createLeague(admin, "Admin Report League");
        Long seasonId = createSeason(admin, leagueId);
        HttpGraphQlTester rick = authenticatedTester("n-ar-rick");
        Long rickTeamId = provisionLeagueMemberAsCaptain(admin, rick, leagueId, seasonId, "Reds");
        HttpGraphQlTester morty = authenticatedTester("n-ar-morty");
        Long mortyTeamId = provisionLeagueMemberAsCaptain(admin, morty, leagueId, seasonId, "Blues");
        Long gameId = createScheduledGame(admin, leagueId, seasonId, rickTeamId, mortyTeamId);

        reportWithScore(admin, gameId);
        awaitNoIncompletePublications();

        for (HttpGraphQlTester captain : List.of(rick, morty)) {
            Map<String, Object> reported = single(notifications(captain), "GameResultReportedNotification");
            assertThat(id(reported, "reporter")).isEqualTo(String.valueOf(adminId));
        }
        assertThat(typenames(notifications(admin))).doesNotContain("GameResultReportedNotification");
    }

    @Test
    void reportGameIssue_reachesLeagueAdminsAndNonAdminGameEditor_notReporter() {
        HttpGraphQlTester admin = provisionedTester("n-issue-admin");
        Long leagueId = createLeague(admin, "Issue League");
        Long seasonId = createSeason(admin, leagueId);
        Long redsTeamId = createLeagueTeam(admin, seasonId, "Reds");
        Long bluesTeamId = createLeagueTeam(admin, seasonId, "Blues");
        Long gameId = createScheduledGame(admin, leagueId, seasonId, redsTeamId, bluesTeamId);

        HttpGraphQlTester coAdmin = provisionedTester("n-issue-coadmin");
        Long coAdminId = getCurrentUserId(coAdmin);
        acceptInvitation(coAdmin, sendInvitation(admin, leagueId, coAdminId));
        admin.document("""
                        mutation { promoteToLeagueAdmin(input: { leagueId: "%d", userId: "%d" }) { __typename } }
                        """.formatted(leagueId, coAdminId))
                .execute()
                .path("promoteToLeagueAdmin.__typename")
                .entity(String.class)
                .isEqualTo("PromoteToLeagueAdminResponse");

        // The scheduling admin is the game's only OWNER; add an EDITOR who is not a league admin.
        HttpGraphQlTester editor = provisionedTester("n-issue-editor");
        Long editorId = getCurrentUserId(editor);
        admin.document("""
                        mutation { addGameEditor(input: { gameId: %d, userId: %d }) { __typename } }
                        """.formatted(gameId, editorId))
                .execute()
                .path("addGameEditor.__typename")
                .entity(String.class)
                .isEqualTo("AddGameEditorResponse");

        HttpGraphQlTester reporter = provisionedTester("n-issue-reporter");
        Long reporterId = getCurrentUserId(reporter);
        acceptInvitation(reporter, sendInvitation(admin, leagueId, reporterId));

        reporter.document("""
                        mutation { reportGameIssue(input: {
                          gameId: "%d", concernType: INCORRECT_SCORE, note: "Final was 90-80"
                        }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("reportGameIssue.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameIssueResponse");
        awaitNoIncompletePublications();

        for (HttpGraphQlTester recipient : List.of(admin, coAdmin, editor)) {
            Map<String, Object> issue = single(notifications(recipient), "GameIssueReportedNotification");
            assertThat(id(issue, "game")).isEqualTo(String.valueOf(gameId));
            assertThat(id(issue, "reporter")).isEqualTo(String.valueOf(reporterId));
            assertThat(issue.get("concernType")).isEqualTo("INCORRECT_SCORE");
            assertThat(issue.get("note")).isEqualTo("Final was 90-80");
        }
        assertThat(typenames(notifications(reporter))).doesNotContain("GameIssueReportedNotification");
    }

    @Test
    void waitlistPromotion_notifiesPromotedUser() {
        HttpGraphQlTester admin = provisionedTester("n-rsvp-admin");
        Long adminId = getCurrentUserId(admin);
        HttpGraphQlTester maya = provisionedTester("n-rsvp-maya");
        Long mayaId = getCurrentUserId(maya);
        HttpGraphQlTester bob = provisionedTester("n-rsvp-bob");
        Long bobId = getCurrentUserId(bob);
        String groupId = admin.document("""
                        mutation {
                          createGroup(input: { name: "Waitlist Group", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
        for (Long userId : List.of(mayaId, bobId)) {
            admin.document("""
                            mutation {
                              addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) { __typename }
                            }
                            """.formatted(groupId, userId))
                    .execute()
                    .path("addGroupMember.__typename")
                    .entity(String.class)
                    .isEqualTo("AddGroupMemberResponse");
        }

        ZonedDateTime anchor = ZonedDateTime.now(ZoneId.of("America/New_York"))
                .plusHours(2)
                .withSecond(0)
                .withNano(0);
        LocalDate today = anchor.toLocalDate();
        String seriesId = admin.document(
                        """
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, recurrence: {}, dtstart: "%s", durationMinutes: 60,
                            sportType: TENNIS, gameDefaults: { tennis: { format: SINGLES, bestOf: 3 } },
                            maxParticipants: 1
                          }) {
                            ... on CreateGameSeriesResponse { series { id } }
                          }
                        }
                        """.formatted(groupId, anchor.minusWeeks(2).toInstant()))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
        rsvp(maya, seriesId, today, "YES", "YES");
        rsvp(bob, seriesId, today, "YES", "WAITLIST");
        rsvp(maya, seriesId, today, "NO", "NO");
        awaitNoIncompletePublications();

        List<Map<String, Object>> bobNotifications = notifications(bob);
        Map<String, Object> promoted = single(bobNotifications, "RsvpWaitlistPromotedNotification");
        assertThat(id(promoted, "series")).isEqualTo(seriesId);
        assertThat(promoted.get("occurrenceDate")).isEqualTo(today.toString());
        assertThat(promoted.get("game")).isNull();
        Map<String, Object> added = single(bobNotifications, "GroupMemberAddedNotification");
        assertThat(id(added, "group")).isEqualTo(groupId);
        assertThat(id(added, "addedBy")).isEqualTo(String.valueOf(adminId));
        assertThat(typenames(notifications(maya))).doesNotContain("RsvpWaitlistPromotedNotification");
    }

    // -------------------------------------------------------------------------
    // Helpers — dispute / void
    // -------------------------------------------------------------------------

    private record DisputeScenario(
            HttpGraphQlTester admin,
            Long adminId,
            HttpGraphQlTester rick,
            Long rickId,
            HttpGraphQlTester morty,
            Long mortyId,
            Long gameId) {}

    /** A league with an admin and two captains, and one scheduled game between their teams. */
    private DisputeScenario disputeScenario(String prefix) {
        return disputeScenario(prefix, authenticatedTester(prefix + "-rick"), authenticatedTester(prefix + "-morty"));
    }

    /** As above, for captains the caller already holds (so it can subscribe before they get any notification). */
    private DisputeScenario disputeScenario(String prefix, HttpGraphQlTester rick, HttpGraphQlTester morty) {
        HttpGraphQlTester admin = provisionedTester(prefix + "-admin");
        Long leagueId = createLeague(admin, prefix + " League");
        Long seasonId = createSeason(admin, leagueId);
        Long rickTeamId = provisionLeagueMemberAsCaptain(admin, rick, leagueId, seasonId, "Reds");
        Long mortyTeamId = provisionLeagueMemberAsCaptain(admin, morty, leagueId, seasonId, "Blues");
        Long gameId = createScheduledGame(admin, leagueId, seasonId, rickTeamId, mortyTeamId);
        return new DisputeScenario(
                admin, getCurrentUserId(admin), rick, getCurrentUserId(rick), morty, getCurrentUserId(morty), gameId);
    }

    private void dispute(HttpGraphQlTester tester, Long gameId, String note) {
        tester.document("""
                        mutation { disputeGameResult(input: { gameId: "%d", note: "%s" }) { __typename } }
                        """.formatted(gameId, note))
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("DisputeGameResultResponse");
    }

    private void confirm(HttpGraphQlTester tester, Long gameId) {
        tester.document("""
                        mutation { confirmGameResult(input: { gameId: "%d" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");
    }

    private void voidResult(HttpGraphQlTester tester, Long gameId, String reason) {
        tester.document("""
                        mutation { voidGameResult(input: { gameId: "%d", reason: "%s" }) { __typename } }
                        """.formatted(gameId, reason))
                .execute()
                .path("voidGameResult.__typename")
                .entity(String.class)
                .isEqualTo("VoidGameResultResponse");
    }

    private void blockUser(HttpGraphQlTester tester, Long userId) {
        tester.document("""
                        mutation { blockUser(input: { userId: %d }) { __typename } }
                        """.formatted(userId))
                .execute()
                .path("blockUser.__typename")
                .entity(String.class)
                .isEqualTo("BlockUserResponse");
    }

    private List<Map<String, Object>> subscribeToResultNotifications(String keycloakSub) throws InterruptedException {
        List<Map<String, Object>> pushes = new CopyOnWriteArrayList<>();
        authenticatedWsTester(keycloakSub)
                .document("""
                        subscription { notificationEvents { notification {
                          __typename
                          ... on GameResultDisputedNotification { note disputedBy { id } }
                          ... on GameResultVoidedNotification { reason voidedBy { id } }
                        } } }
                        """)
                .executeSubscription()
                .toFlux()
                .map(response -> response.path("notificationEvents.notification")
                        .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                        .get())
                .subscribe(pushes::add);
        Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);
        return pushes;
    }

    // -------------------------------------------------------------------------
    // Helpers — notifications
    // -------------------------------------------------------------------------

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

    /** The only notification of {@code typename}; fails when there are none or several. */
    private static Map<String, Object> single(List<Map<String, Object>> notifications, String typename) {
        List<Map<String, Object>> matches = notifications.stream()
                .filter(n -> typename.equals(n.get("__typename")))
                .toList();
        assertThat(matches).as("%s notifications", typename).hasSize(1);
        return matches.getFirst();
    }

    @SuppressWarnings("unchecked")
    private static String id(Map<String, Object> notification, String link) {
        Map<String, Object> target = (Map<String, Object>) notification.get(link);
        assertThat(target).as("link %s", link).isNotNull();
        return (String) target.get("id");
    }

    /** The ids under {@code league.organization.leagues} of a pushed notification. */
    @SuppressWarnings("unchecked")
    private static List<String> organizationLeagueIds(Map<String, Object> notification) {
        Map<String, Object> league = (Map<String, Object>) notification.get("league");
        Map<String, Object> organization = (Map<String, Object>) league.get("organization");
        Map<String, Object> leagues = (Map<String, Object>) organization.get("leagues");
        return ((List<Map<String, Object>>) leagues.get("edges"))
                .stream()
                        .map(edge -> (String) ((Map<String, Object>) edge.get("node")).get("id"))
                        .toList();
    }

    private static Map<String, Object> awaitPush(List<Map<String, Object>> pushes, String typename) {
        return awaitPush(pushes, push -> typename.equals(push.get("__typename")));
    }

    private static Map<String, Object> awaitPush(
            List<Map<String, Object>> pushes, Predicate<Map<String, Object>> match) {
        return Awaitility.await()
                .atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(100))
                .until(() -> pushes.stream().filter(match).findFirst().orElse(null), Objects::nonNull);
    }

    private void awaitNoIncompletePublications() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(incompletePublications()).isZero());
    }

    // -------------------------------------------------------------------------
    // Helpers — GraphQL seeds
    // -------------------------------------------------------------------------

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private Long createLeague(HttpGraphQlTester admin, String name) {
        return createLeague(admin, name, "PUBLIC");
    }

    private Long createLeague(HttpGraphQlTester admin, String name, String visibility) {
        return createLeague(admin, createOrganization(admin, name + " Org"), name, visibility);
    }

    private String createOrganization(HttpGraphQlTester admin, String name) {
        return admin.document("""
                        mutation { createOrganization(input: { name: "%s" }) {
                          ... on CreateOrganizationResponse { organization { id } }
                        } }
                        """.formatted(name))
                .execute()
                .path("createOrganization.organization.id")
                .entity(String.class)
                .get();
    }

    private Long createLeague(HttpGraphQlTester admin, String orgId, String name, String visibility) {
        return Long.parseLong(admin.document("""
                        mutation { createLeague(input: {
                          organizationId: %s, name: "%s",
                          sportType: BASKETBALL, visibility: %s, timezone: "America/New_York",
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) {
                          ... on CreateLeagueResponse { league { id } }
                        } }
                        """.formatted(orgId, name, visibility))
                .execute()
                .path("createLeague.league.id")
                .entity(String.class)
                .get());
    }

    private Long createSeason(HttpGraphQlTester admin, Long leagueId) {
        return Long.parseLong(admin.document("""
                        mutation { createSeason(input: { leagueId: %d, name: "2026" }) {
                          ... on CreateSeasonResponse { season { id } }
                        } }
                        """.formatted(leagueId))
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
            HttpGraphQlTester admin, Long leagueId, Long seasonId, Long homeTeamId, Long awayTeamId) {
        return Long.parseLong(admin.document("""
                        mutation { createScheduledGame(input: {
                          leagueId: "%d", seasonId: "%d",
                          homeTeamId: "%d", awayTeamId: "%d",
                          startDate: "2026-06-01T18:00:00Z"
                        }) {
                          ... on CreateScheduledGameResponse { game { id } }
                        } }
                        """.formatted(leagueId, seasonId, homeTeamId, awayTeamId))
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

    private void removeLeagueMember(HttpGraphQlTester admin, Long leagueId, Long userId) {
        admin.document("""
                        mutation { removeLeagueMember(input: { leagueId: "%d", userId: "%d" }) { __typename } }
                        """.formatted(leagueId, userId))
                .execute()
                .path("removeLeagueMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveLeagueMemberResponse");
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

    /**
     * Makes {@code member} a league member via invitation, rosters them onto a new team and sets
     * them as its captain. Returns the team id.
     */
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

    /** Reports 90-80 for the game's two team instances. */
    private void reportWithScore(HttpGraphQlTester tester, Long gameId) {
        List<Long> teamInstanceIds = selectLongs("SELECT id FROM team_instance WHERE game_id = ? ORDER BY id", gameId);
        tester.document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%d",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%d", value: 90 },
                            { teamInstanceId: "%d", value: 80 }
                          ] } }
                        }) { __typename } }
                        """.formatted(gameId, teamInstanceIds.get(0), teamInstanceIds.get(1)))
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse");
    }

    private void rsvp(HttpGraphQlTester tester, String seriesId, LocalDate date, String answer, String expectedStatus) {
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
                .isEqualTo(expectedStatus);
    }

    // -------------------------------------------------------------------------
    // Helpers — raw SQL
    // -------------------------------------------------------------------------

    private long incompletePublications() {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement(
                            "SELECT count(*) FROM event_publication WHERE completion_date IS NULL");
                    var rs = stmt.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        });
    }

    private Long selectLong(String sql, Long... params) {
        List<Long> values = selectLongs(sql, params);
        assertThat(values).as(sql).hasSize(1);
        return values.getFirst();
    }

    private List<Long> selectLongs(String sql, Long... params) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement(sql)) {
                for (int i = 0; i < params.length; i++) {
                    stmt.setLong(i + 1, params[i]);
                }
                try (var rs = stmt.executeQuery()) {
                    List<Long> values = new ArrayList<>();
                    while (rs.next()) {
                        values.add(rs.getLong(1));
                    }
                    return values;
                }
            }
        });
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
