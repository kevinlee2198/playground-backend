package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.awaitility.Awaitility;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import reactor.core.Disposable;

class LeagueNotificationIntegrationTest extends AbstractIntegrationTest {

    private static final String NOTIFICATIONS_QUERY = """
            query {
              notifications(first: 50) { edges { node {
                __typename
                ... on InvitationReceivedNotification {
                  community { id kind name } invitation { id } inviter { name user { id } }
                }
                ... on MemberJoinedNotification { community { id kind name } person { user { id } } }
                ... on MemberRemovedNotification { community { id } communityName removedBy { name user { id } } }
                ... on LeagueArchivedNotification { leagueName archivedBy { name user { id } } }
                ... on GameScheduledNotification { game { id } }
                ... on GameIssueReportedNotification {
                  game { id } reporter { name user { id } } concernType note
                }
                ... on GameResultReportedNotification { game { id } reporter { name user { id } } }
                ... on GameResultConfirmedNotification { game { id } confirmedBy { name user { id } } }
                ... on GameResultDisputedNotification { game { id } note disputedBy { name user { id } } }
                ... on GameResultReopenedNotification { game { id } reason reopenedBy { name user { id } } }
              } } }
            }
            """;

    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    @Autowired
    private EntityManagerFactory emf;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void inviteAccepted_notifiesInviteeOfInvitationOnly_andInviterOfWhoJoined() {
        HttpGraphQlTester admin = provisionedTester("n-invite-admin");
        Long adminId = getCurrentUserId(admin);
        Long leagueId = createLeague(admin, "Invite League");
        HttpGraphQlTester member = provisionedTester("n-invite-member");
        Long memberId = getCurrentUserId(member);

        String invitationId = sendInvitation(admin, leagueId, memberId);
        awaitNoIncompletePublications();

        List<Map<String, Object>> memberNotifications = notifications(member);
        assertThat(typenames(memberNotifications)).containsExactly("InvitationReceivedNotification");
        Map<String, Object> received = memberNotifications.getFirst();
        assertThat(id(received, "invitation")).isEqualTo(invitationId);
        assertNames(received, "inviter", adminId);
        Map<String, Object> league = Map.of("id", leagueId.toString(), "kind", "LEAGUE", "name", "Invite League");
        assertThat(received.get("community")).isEqualTo(league);

        acceptInvitation(member, invitationId);
        awaitNoIncompletePublications();

        assertThat(single(notifications(member), "InvitationReceivedNotification")
                        .get("invitation"))
                .isNull();
        List<Map<String, Object>> adminNotifications = notifications(admin);
        assertThat(typenames(adminNotifications)).containsExactly("MemberJoinedNotification");
        Map<String, Object> joined = adminNotifications.getFirst();
        assertThat(joined.get("community")).isEqualTo(league);
        assertThat(joined.get("person")).extracting("user").isEqualTo(Map.of("id", memberId.toString()));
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

        new LeagueTestFixtures(admin).removeMember(leagueId.toString(), removedId);
        MemberTestFixtures.does(leaver, MemberTestFixtures.leave("leagueId", leagueId.toString()));
        awaitNoIncompletePublications();

        Map<String, Object> removal = single(notifications(removed), "MemberRemovedNotification");
        assertThat(removal.get("community")).isNull();
        assertThat(removal.get("communityName")).isEqualTo("Remove League");
        assertNames(removal, "removedBy", adminId);

        assertThat(typenames(notifications(leaver))).doesNotContain("MemberRemovedNotification");
        assertThat(typenames(notifications(admin)))
                .containsExactly("MemberJoinedNotification", "MemberJoinedNotification");
    }

    @Test
    void whoIsRemovedFromAnOrganization_isTold_andWhoLeavesItIsNot() {
        HttpGraphQlTester admin = provisionedTester("n-org-admin");
        Long adminId = getCurrentUserId(admin);
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin);
        String organization = leagues.createOrganization("Metro");
        HttpGraphQlTester removed = provisionedTester("n-org-removed");
        Long removedId = getCurrentUserId(removed);
        HttpGraphQlTester leaver = provisionedTester("n-org-leaver");
        leagues.addOrgAdmin(organization, removed, removedId);
        leagues.addOrgAdmin(organization, leaver, getCurrentUserId(leaver));

        leagues.removeOrgAdmin(organization, removedId);
        MemberTestFixtures.does(leaver, MemberTestFixtures.leave("organizationId", organization));
        awaitNoIncompletePublications();

        Map<String, Object> removal = single(notifications(removed), "MemberRemovedNotification");
        assertThat(removal.get("community")).isEqualTo(Map.of("id", organization));
        assertThat(removal.get("communityName")).isEqualTo("Metro");
        assertNames(removal, "removedBy", adminId);
        assertThat(typenames(notifications(leaver))).doesNotContain("MemberRemovedNotification");
    }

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

        new LeagueTestFixtures(admin).removeMember(leagueId.toString(), memberId);

        memberWs.document(leagueQuery).execute().path("league").valueIsNull();
    }

    @Test
    void liveNotificationPush_afterRemoval_seesCurrentRoles() throws InterruptedException {
        HttpGraphQlTester admin = provisionedTester("n-ws-push-admin");
        Long leagueId = createLeague(admin, "WS Push League", "UNLISTED");
        HttpGraphQlTester member = provisionedTester("n-ws-push-member");
        Long memberId = getCurrentUserId(member);
        acceptInvitation(member, sendInvitation(admin, leagueId, memberId));

        WebSocketGraphQlTester memberWs = authenticatedWsTester("n-ws-push-member");
        List<Map<String, Object>> pushes = new CopyOnWriteArrayList<>();
        Disposable subscription = memberWs.document("""
                        subscription { notificationEvents { notification {
                          __typename
                          ... on MemberRemovedNotification { community { id } communityName }
                        } } }
                        """)
                .executeSubscription()
                .toFlux()
                .skip(1)
                .map(response -> response.path("notificationEvents.notification")
                        .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                        .get())
                .subscribe(pushes::add);
        Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

        new LeagueTestFixtures(admin).removeMember(leagueId.toString(), memberId);
        Map<String, Object> removal = awaitPush(pushes, "MemberRemovedNotification");
        subscription.dispose();

        assertThat(removal.get("community")).isNull();
        assertThat(removal.get("communityName")).isEqualTo("WS Push League");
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
        acceptInvitation(member, sendInvitation(admin, publicId, memberId));

        WebSocketGraphQlTester memberWs = authenticatedWsTester("n-ws-shared-member");
        List<Map<String, Object>> pushes = new CopyOnWriteArrayList<>();
        Disposable subscription = memberWs.document("""
                        subscription { notificationEvents { notification {
                          __typename
                          ... on MemberRemovedNotification {
                            community {
                              id
                              ... on League { organization { leagues(first: 10) { edges { node { id } } } } }
                            }
                          }
                        } } }
                        """)
                .executeSubscription()
                .toFlux()
                .skip(1)
                .map(response -> response.path("notificationEvents.notification")
                        .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                        .get())
                .subscribe(pushes::add);
        Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

        memberWs.document("""
                        query { organization(id: "%s") { leagues(first: 10) { edges { node { id } } } } }
                        """.formatted(orgId))
                .execute()
                .path("organization.leagues.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(String.valueOf(publicId), String.valueOf(unlistedId));

        LeagueTestFixtures leagues = new LeagueTestFixtures(admin);
        leagues.removeMember(unlistedId.toString(), memberId);
        leagues.removeMember(publicId.toString(), memberId);
        Map<String, Object> removal = awaitPush(
                pushes,
                push -> "MemberRemovedNotification".equals(push.get("__typename"))
                        && push.get("community") instanceof Map<?, ?> community
                        && String.valueOf(publicId).equals(community.get("id")));
        subscription.dispose();

        assertThat(organizationLeagueIds(removal)).containsExactly(String.valueOf(publicId));
    }

    @Test
    void captainReports_onlyOpposingCaptainNotified_thenConfirm_notifiesTheTeams_andNotTheAdmins() {
        HttpGraphQlTester admin = provisionedTester("n-result-admin");
        Long leagueId = createLeague(admin, "Result League");
        Long seasonId = createSeason(admin, leagueId);
        HttpGraphQlTester rick = authenticatedTester("n-rick");
        Long rickTeamId = provisionLeagueMemberAsCaptain(admin, rick, leagueId, seasonId, "Reds");
        Long rickId = getCurrentUserId(rick);
        HttpGraphQlTester morty = authenticatedTester("n-morty");
        Long mortyTeamId = provisionLeagueMemberAsCaptain(admin, morty, leagueId, seasonId, "Blues");
        Long mortyId = getCurrentUserId(morty);

        Long gameId = createScheduledGame(admin, seasonId, rickTeamId, mortyTeamId);
        awaitNoIncompletePublications();
        assertThat(id(single(notifications(rick), "GameScheduledNotification"), "game"))
                .isEqualTo(String.valueOf(gameId));
        assertThat(id(single(notifications(morty), "GameScheduledNotification"), "game"))
                .isEqualTo(String.valueOf(gameId));
        assertThat(typenames(notifications(admin))).doesNotContain("GameScheduledNotification");

        reportWithScore(rick, gameId);
        awaitNoIncompletePublications();
        Map<String, Object> reported = single(notifications(morty), "GameResultReportedNotification");
        assertThat(id(reported, "game")).isEqualTo(String.valueOf(gameId));
        assertNames(reported, "reporter", rickId);
        assertThat(typenames(notifications(rick))).doesNotContain("GameResultReportedNotification");
        assertThat(typenames(notifications(admin))).doesNotContain("GameResultReportedNotification");

        confirm(morty, gameId);
        awaitNoIncompletePublications();
        Map<String, Object> confirmed = single(notifications(rick), "GameResultConfirmedNotification");
        assertThat(id(confirmed, "game")).isEqualTo(String.valueOf(gameId));
        assertNames(confirmed, "confirmedBy", mortyId);
        for (HttpGraphQlTester notTold : List.of(morty, admin)) {
            assertThat(typenames(notifications(notTold))).doesNotContain("GameResultConfirmedNotification");
        }
    }

    @Test
    void notificationEventsSubscriber_receivesDisputedAndReopened_withResolvedTypename() throws InterruptedException {
        HttpGraphQlTester rick = provisionedTester("n-sub-rick");
        HttpGraphQlTester morty = provisionedTester("n-sub-morty");
        List<Map<String, Object>> reporterPushes = subscribeToResultNotifications("n-sub-rick");
        List<Map<String, Object>> captainPushes = subscribeToResultNotifications("n-sub-morty");
        DisputeScenario s = disputeScenario("n-sub", rick, morty);

        reportWithScore(s.rick(), s.gameId());
        dispute(s.morty(), s.gameId(), "wrong score");
        Map<String, Object> disputed = awaitPush(reporterPushes, "GameResultDisputedNotification");
        assertThat(disputed.get("note")).isEqualTo("wrong score");
        assertNames(disputed, "disputedBy", s.mortyId());

        reportWithScore(s.rick(), s.gameId());
        confirm(s.morty(), s.gameId());
        MemberTestFixtures.does(s.admin(), LeagueTestFixtures.reopen(s.gameId()));
        Map<String, Object> reopened = awaitPush(captainPushes, "GameResultReopenedNotification");
        assertThat(reopened.get("reason")).isEqualTo("Wrong score");
        assertThat(reopened.get("reopenedBy"))
                .extracting("user")
                .isEqualTo(Map.of("id", s.adminId().toString()));
        assertThat(awaitPush(reporterPushes, "GameResultReopenedNotification").get("reason"))
                .isEqualTo("Wrong score");
    }

    @Test
    void aCaptainInABlockWithTheAdmin_isToldWhyAResultWasReopened_withoutNameAndAccount() {
        DisputeScenario s = disputeScenario("n-blk-reopen");
        blockUser(s.rick(), s.adminId());
        blockUser(s.admin(), s.mortyId());
        MemberTestFixtures.does(
                s.admin(),
                LeagueTestFixtures.forfeit(
                        s.gameId(), rosters.sidesOf(s.gameId()).getFirst()));

        MemberTestFixtures.does(s.admin(), LeagueTestFixtures.reopen(s.gameId()));
        awaitNoIncompletePublications();

        assertThat(List.of(s.rick(), s.morty())).allSatisfy(captain -> {
            Map<String, Object> reopened = single(notifications(captain), "GameResultReopenedNotification");
            assertThat(reopened.get("reason")).isEqualTo("Wrong score");
            assertNamesNobody(reopened, "reopenedBy");
        });
    }

    @Test
    void notificationEventsSubscriber_receivesLeagueArchived_withResolvedTypename() throws InterruptedException {
        HttpGraphQlTester admin = provisionedTester("n-archive-admin");
        Long adminId = getCurrentUserId(admin);
        Long leagueId = createLeague(admin, "Archive League");
        HttpGraphQlTester member = provisionedTester("n-archive-member");
        List<Map<String, Object>> pushes = new CopyOnWriteArrayList<>();
        Disposable subscription = authenticatedWsTester("n-archive-member")
                .document("""
                        subscription { notificationEvents { notification {
                          __typename
                          ... on LeagueArchivedNotification { leagueName cancelledGameCount archivedBy { name user { id } } }
                        } } }
                        """)
                .executeSubscription()
                .toFlux()
                .skip(1)
                .map(response -> response.path("notificationEvents.notification")
                        .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                        .get())
                .subscribe(pushes::add);
        Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);
        String invitationId = sendInvitation(admin, leagueId, getCurrentUserId(member));
        awaitPush(pushes, "InvitationReceivedNotification");
        acceptInvitation(member, invitationId);

        admin.document("mutation { archiveLeague(leagueId: \"%d\") { __typename } }".formatted(leagueId))
                .execute()
                .path("archiveLeague.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveLeagueResponse");
        Map<String, Object> archived = awaitPush(pushes, "LeagueArchivedNotification");
        subscription.dispose();

        assertThat(archived.get("leagueName")).isEqualTo("Archive League");
        assertThat(archived.get("cancelledGameCount")).isEqualTo(0);
        assertNames(archived, "archivedBy", adminId);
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
    void blockMidSubscription_disputeNoteAndDisputerWithheldOnTheNextEvent() throws InterruptedException {
        DisputeScenario s = disputeScenario("n-mid");
        Long secondGameId = createScheduledGame(s.admin(), s.seasonId(), s.rickTeamId(), s.mortyTeamId());
        reportWithScore(s.rick(), s.gameId());
        reportWithScore(s.rick(), secondGameId);
        awaitNoIncompletePublications();
        List<Map<String, Object>> reporterPushes = subscribeToResultNotifications("n-mid-rick");

        dispute(s.morty(), s.gameId(), "first note");
        Map<String, Object> beforeBlock = awaitPush(reporterPushes, "GameResultDisputedNotification");
        blockUser(s.morty(), s.rickId());
        dispute(s.morty(), secondGameId, "second note");
        Map<String, Object> afterBlock = awaitPush(
                reporterPushes,
                push -> "GameResultDisputedNotification".equals(push.get("__typename")) && push != beforeBlock);

        assertThat(beforeBlock.get("note")).isEqualTo("first note");
        assertNames(beforeBlock, "disputedBy", s.mortyId());
        assertThat(afterBlock.get("note")).isNull();
        assertNamesNobody(afterBlock, "disputedBy");
    }

    @Test
    void whoSentAScore_isNotNamedToACaptainInABlock() {
        DisputeScenario s = disputeScenario("n-blk-sent");
        Long secondGameId = createScheduledGame(s.admin(), s.seasonId(), s.rickTeamId(), s.mortyTeamId());
        blockUser(s.rick(), s.mortyId());

        reportWithScore(s.rick(), s.gameId());
        reportWithScore(s.morty(), secondGameId);
        awaitNoIncompletePublications();

        Map<String, Object> toMorty = single(notifications(s.morty()), "GameResultReportedNotification");
        assertThat(id(toMorty, "game")).isEqualTo(s.gameId().toString());
        assertNamesNobody(toMorty, "reporter");
        Map<String, Object> toRick = single(notifications(s.rick()), "GameResultReportedNotification");
        assertThat(id(toRick, "game")).isEqualTo(secondGameId.toString());
        assertNamesNobody(toRick, "reporter");
    }

    @Test
    void theAdminWhoEnteredAScore_isNotNamedToCaptainsInABlock() {
        DisputeScenario s = disputeScenario("n-blk-confirm");
        blockUser(s.rick(), s.adminId());
        blockUser(s.admin(), s.mortyId());

        reportWithScore(s.admin(), s.gameId());
        awaitNoIncompletePublications();

        assertThat(List.of(s.rick(), s.morty())).allSatisfy(captain -> {
            Map<String, Object> confirmed = single(notifications(captain), "GameResultConfirmedNotification");
            assertThat(id(confirmed, "game")).isEqualTo(s.gameId().toString());
            assertNamesNobody(confirmed, "confirmedBy");
        });
    }

    @Test
    void whoObjectedToAScore_isNotNamedInABlock() {
        DisputeScenario s = disputeScenario("n-blk-object");
        blockUser(s.rick(), s.mortyId());
        blockUser(s.morty(), s.adminId());
        reportWithScore(s.rick(), s.gameId());

        dispute(s.morty(), s.gameId(), "wrong score");
        awaitNoIncompletePublications();

        assertThat(List.of(s.rick(), s.admin())).allSatisfy(told -> {
            Map<String, Object> disputed = single(notifications(told), "GameResultDisputedNotification");
            assertThat(id(disputed, "game")).isEqualTo(s.gameId().toString());
            assertNamesNobody(disputed, "disputedBy");
        });
    }

    @Test
    void whoReportedAnIssue_isNotNamedToAnAdminInABlock() {
        DisputeScenario s = disputeScenario("n-blk-issue");
        new LeagueTestFixtures(s.admin()).changeRole(s.leagueId().toString(), s.mortyId(), "ADMIN");
        blockUser(s.rick(), s.mortyId());
        blockUser(s.admin(), s.rickId());

        reportIssue(s.rick(), s.gameId());
        awaitNoIncompletePublications();

        assertThat(List.of(s.admin(), s.morty())).allSatisfy(told -> {
            Map<String, Object> issue = single(notifications(told), "GameIssueReportedNotification");
            assertThat(id(issue, "game")).isEqualTo(s.gameId().toString());
            assertThat(issue.get("concernType")).isEqualTo("INCORRECT_SCORE");
            assertNamesNobody(issue, "reporter");
            assertThat(issue.get("note")).isNull();
        });
    }

    @Test
    void whoArchivedALeague_isNotNamedToMembersInABlock() {
        DisputeScenario s = disputeScenario("n-blk-archive");
        blockUser(s.rick(), s.adminId());
        blockUser(s.admin(), s.mortyId());

        MemberTestFixtures.does(s.admin(), "archiveLeague(leagueId: \"%d\")".formatted(s.leagueId()));
        awaitNoIncompletePublications();

        assertThat(List.of(s.rick(), s.morty())).allSatisfy(member -> {
            Map<String, Object> archived = single(notifications(member), "LeagueArchivedNotification");
            assertThat(archived.get("leagueName")).isEqualTo("n-blk-archive League");
            assertNamesNobody(archived, "archivedBy");
        });
    }

    @Test
    void whoInvitedSomebody_isNotNamedToThemInABlock() {
        DisputeScenario s = disputeScenario("n-blk-invite");
        blockUser(s.rick(), s.adminId());
        blockUser(s.admin(), s.mortyId());
        awaitNoIncompletePublications();

        assertThat(List.of(s.rick(), s.morty())).allSatisfy(member -> {
            Map<String, Object> invited = single(notifications(member), "InvitationReceivedNotification");
            assertThat(invited.get("community")).extracting("name").isEqualTo("n-blk-invite League");
            assertNamesNobody(invited, "inviter");
        });
    }

    @Test
    void whoRemovedAMember_isNotNamedToThemInABlock() {
        DisputeScenario s = disputeScenario("n-blk-remove");
        LeagueTestFixtures leagues = new LeagueTestFixtures(s.admin());
        leagues.removeMember(s.leagueId().toString(), s.rickId());
        leagues.removeMember(s.leagueId().toString(), s.mortyId());
        blockUser(s.rick(), s.adminId());
        blockUser(s.admin(), s.mortyId());
        awaitNoIncompletePublications();

        assertThat(List.of(s.rick(), s.morty())).allSatisfy(member -> {
            Map<String, Object> removal = single(notifications(member), "MemberRemovedNotification");
            assertThat(removal.get("communityName")).isEqualTo("n-blk-remove League");
            assertNamesNobody(removal, "removedBy");
        });
    }

    @Test
    void aForfeitTakenBack_isToldToThePlayersWhileTheGameIsAhead_andLaterOnlyToTheCaptains() {
        DisputeScenario s = disputeScenario("n-on-again");
        LeagueTestFixtures leagues = new LeagueTestFixtures(s.admin());
        HttpGraphQlTester player = provisionedTester("n-on-again-player");
        Long playerId = getCurrentUserId(player);
        String leagueId = s.leagueId().toString();
        leagues.addMember(leagueId, player, playerId);
        leagues.addPlayerToTeam(s.rickTeamId().toString(), leagues.memberId(leagueId, playerId));
        String season = s.seasonId().toString();
        String ahead = leagues.scheduleGame(
                season, s.rickTeamId().toString(), s.mortyTeamId().toString(), "PUBLIC");
        String begun = leagues.scheduleGameThatHasBegun(
                season, s.rickTeamId().toString(), s.mortyTeamId().toString(), "PUBLIC");

        for (String gameId : List.of(ahead, begun)) {
            MemberTestFixtures.does(s.admin(), LeagueTestFixtures.forfeit(gameId, leagues.sideId(gameId, "Reds")));
            MemberTestFixtures.does(s.admin(), LeagueTestFixtures.reopen(gameId));
        }
        awaitNoIncompletePublications();

        assertThat(typenames(notifications(player)))
                .filteredOn("GameForfeitedNotification"::equals)
                .hasSize(2);
        assertThat(id(single(notifications(player), "GameResultReopenedNotification"), "game"))
                .isEqualTo(ahead);
        for (HttpGraphQlTester captain : List.of(s.rick(), s.morty())) {
            assertThat(typenames(notifications(captain)))
                    .filteredOn("GameResultReopenedNotification"::equals)
                    .hasSize(2);
        }
    }

    @Test
    void anAdminOfTheOrganization_hearsOfAnObjection_andOfAScoreNoCaptainMayConfirm() {
        DisputeScenario s = disputeScenario("n-org");
        LeagueTestFixtures leagues = new LeagueTestFixtures(s.admin());
        HttpGraphQlTester organizer = provisionedTester("n-org-organizer");
        String organizationId = jdbcTemplate.queryForObject(
                "SELECT organization_id::text FROM league WHERE id = ?", String.class, s.leagueId());
        leagues.addOrgAdmin(organizationId, organizer, getCurrentUserId(organizer));
        reportWithScore(s.rick(), s.gameId());
        dispute(s.morty(), s.gameId(), "wrong score");
        leagues.addPlayerToTeam(
                s.rickTeamId().toString(), leagues.memberId(s.leagueId().toString(), s.mortyId()));
        Long nobodyConfirms = createScheduledGame(s.admin(), s.seasonId(), s.rickTeamId(), s.mortyTeamId());

        reportWithScore(s.rick(), nobodyConfirms);
        awaitNoIncompletePublications();

        for (HttpGraphQlTester told : List.of(organizer, s.admin())) {
            assertThat(single(notifications(told), "GameResultDisputedNotification")
                            .get("note"))
                    .isEqualTo("wrong score");
            assertThat(id(single(notifications(told), "GameResultReportedNotification"), "game"))
                    .isEqualTo(nobodyConfirms.toString());
        }
    }

    @Test
    void theOnlyOtherCaptainAlsoPlaysForTheReportingTeam_theAdminsAreToldInstead() {
        DisputeScenario s = disputeScenario("n-both-teams");
        LeagueTestFixtures leagues = new LeagueTestFixtures(s.admin());
        leagues.addPlayerToTeam(
                s.rickTeamId().toString(), leagues.memberId(s.leagueId().toString(), s.mortyId()));

        reportWithScore(s.rick(), s.gameId());
        awaitNoIncompletePublications();

        Map<String, Object> reported = single(notifications(s.admin()), "GameResultReportedNotification");
        assertNames(reported, "reporter", s.rickId());
        assertThat(typenames(notifications(s.morty()))).doesNotContain("GameResultReportedNotification");
    }

    @Test
    void theOtherTeamIsDeleted_theAdminsAreToldInsteadOfItsCaptain() {
        DisputeScenario s = disputeScenario("n-team-gone");
        MemberTestFixtures.does(s.admin(), "deleteLeagueTeam(teamId: %d)".formatted(s.mortyTeamId()));

        reportWithScore(s.rick(), s.gameId());
        awaitNoIncompletePublications();

        assertNames(single(notifications(s.admin()), "GameResultReportedNotification"), "reporter", s.rickId());
        assertThat(typenames(notifications(s.morty()))).doesNotContain("GameResultReportedNotification");
    }

    @Test
    void adminReports_bothCaptainsAreToldItIsConfirmed() {
        HttpGraphQlTester admin = provisionedTester("n-admin-report-admin");
        Long adminId = getCurrentUserId(admin);
        Long leagueId = createLeague(admin, "Admin Report League");
        Long seasonId = createSeason(admin, leagueId);
        HttpGraphQlTester rick = authenticatedTester("n-ar-rick");
        Long rickTeamId = provisionLeagueMemberAsCaptain(admin, rick, leagueId, seasonId, "Reds");
        HttpGraphQlTester morty = authenticatedTester("n-ar-morty");
        Long mortyTeamId = provisionLeagueMemberAsCaptain(admin, morty, leagueId, seasonId, "Blues");
        Long gameId = createScheduledGame(admin, seasonId, rickTeamId, mortyTeamId);

        reportWithScore(admin, gameId);
        awaitNoIncompletePublications();

        for (HttpGraphQlTester captain : List.of(rick, morty)) {
            Map<String, Object> confirmed = single(notifications(captain), "GameResultConfirmedNotification");
            assertNames(confirmed, "confirmedBy", adminId);
            assertThat(typenames(notifications(captain))).doesNotContain("GameResultReportedNotification");
        }
        assertThat(typenames(notifications(admin))).doesNotContain("GameResultConfirmedNotification");
    }

    @Test
    void reportGameIssue_reachesLeagueAdminsAndNonAdminGameEditor_notReporter() {
        HttpGraphQlTester admin = provisionedTester("n-issue-admin");
        Long leagueId = createLeague(admin, "Issue League");
        Long seasonId = createSeason(admin, leagueId);
        Long redsTeamId = createLeagueTeam(admin, seasonId, "Reds");
        Long bluesTeamId = createLeagueTeam(admin, seasonId, "Blues");
        Long gameId = createScheduledGame(admin, seasonId, redsTeamId, bluesTeamId);

        HttpGraphQlTester coAdmin = provisionedTester("n-issue-coadmin");
        Long coAdminId = getCurrentUserId(coAdmin);
        acceptInvitation(coAdmin, sendInvitation(admin, leagueId, coAdminId));
        new LeagueTestFixtures(admin).changeRole(leagueId.toString(), coAdminId, "ADMIN");

        HttpGraphQlTester editor = provisionedTester("n-issue-editor");
        Long editorId = getCurrentUserId(editor);
        GameRolesByHand.makeEditor(jdbcTemplate, gameId.toString(), editorId);

        HttpGraphQlTester reporter = provisionedTester("n-issue-reporter");
        Long reporterId = getCurrentUserId(reporter);
        acceptInvitation(reporter, sendInvitation(admin, leagueId, reporterId));

        reportIssue(reporter, gameId);
        awaitNoIncompletePublications();

        for (HttpGraphQlTester recipient : List.of(admin, coAdmin, editor)) {
            Map<String, Object> issue = single(notifications(recipient), "GameIssueReportedNotification");
            assertThat(id(issue, "game")).isEqualTo(String.valueOf(gameId));
            assertNames(issue, "reporter", reporterId);
            assertThat(issue.get("concernType")).isEqualTo("INCORRECT_SCORE");
            assertThat(issue.get("note")).isEqualTo("Final was 90-80");
        }
        assertThat(typenames(notifications(reporter))).doesNotContain("GameIssueReportedNotification");
    }

    @Test
    void removingAGroupMember_notifiesThem() {
        HttpGraphQlTester admin = provisionedTester("n-group-admin");
        HttpGraphQlTester bob = provisionedTester("n-group-bob");
        Long bobId = getCurrentUserId(bob);
        GroupTestFixtures groups = new GroupTestFixtures(admin);
        String groupId = groups.createGroup("Evening Group");
        groups.addMember(groupId, bob, bobId);

        groups.removeMember(groupId, bobId);
        awaitNoIncompletePublications();

        Map<String, Object> removal = single(notifications(bob), "MemberRemovedNotification");
        assertThat(removal.get("community")).isNull();
        assertThat(removal.get("communityName")).isEqualTo("Evening Group");
        assertNames(removal, "removedBy", getCurrentUserId(admin));
    }

    private record DisputeScenario(
            HttpGraphQlTester admin,
            Long adminId,
            HttpGraphQlTester rick,
            Long rickId,
            HttpGraphQlTester morty,
            Long mortyId,
            Long leagueId,
            Long seasonId,
            Long rickTeamId,
            Long mortyTeamId,
            Long gameId) {}

    private DisputeScenario disputeScenario(String prefix) {
        return disputeScenario(prefix, authenticatedTester(prefix + "-rick"), authenticatedTester(prefix + "-morty"));
    }

    private DisputeScenario disputeScenario(String prefix, HttpGraphQlTester rick, HttpGraphQlTester morty) {
        HttpGraphQlTester admin = provisionedTester(prefix + "-admin");
        Long leagueId = createLeague(admin, prefix + " League");
        Long seasonId = createSeason(admin, leagueId);
        Long rickTeamId = provisionLeagueMemberAsCaptain(admin, rick, leagueId, seasonId, "Reds");
        Long mortyTeamId = provisionLeagueMemberAsCaptain(admin, morty, leagueId, seasonId, "Blues");
        Long gameId = createScheduledGame(admin, seasonId, rickTeamId, mortyTeamId);
        return new DisputeScenario(
                admin,
                getCurrentUserId(admin),
                rick,
                getCurrentUserId(rick),
                morty,
                getCurrentUserId(morty),
                leagueId,
                seasonId,
                rickTeamId,
                mortyTeamId,
                gameId);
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

    private static void reportIssue(HttpGraphQlTester tester, Long gameId) {
        MemberTestFixtures.does(tester, LeagueTestFixtures.reportIssue(gameId, "INCORRECT_SCORE", "Final was 90-80"));
    }

    private void confirm(HttpGraphQlTester tester, Long gameId) {
        List<Long> sideIds = rosters.sidesOf(gameId);
        MemberTestFixtures.does(tester, LeagueTestFixtures.confirm(gameId, sideIds.get(0), 90, sideIds.get(1), 80));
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
                          ... on GameResultDisputedNotification { note disputedBy { name user { id } } }
                          ... on GameResultReopenedNotification { reason reopenedBy { user { id } } }
                        } } }
                        """)
                .executeSubscription()
                .toFlux()
                .skip(1)
                .map(response -> response.path("notificationEvents.notification")
                        .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                        .get())
                .subscribe(pushes::add);
        Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);
        return pushes;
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

    private static void assertNames(Map<String, Object> notification, String field, Long userId) {
        assertThat(notification.get(field))
                .as(field)
                .satisfies(person -> assertThat(person).extracting("name").isNotNull())
                .extracting("user")
                .isEqualTo(Map.of("id", userId.toString()));
    }

    private static void assertNamesNobody(Map<String, Object> notification, String field) {
        assertThat(notification.get(field)).as(field).extracting("name", "user").containsExactly(null, null);
    }

    @SuppressWarnings("unchecked")
    private static String id(Map<String, Object> notification, String link) {
        Map<String, Object> target = (Map<String, Object>) notification.get(link);
        assertThat(target).as("link %s", link).isNotNull();
        return (String) target.get("id");
    }

    @SuppressWarnings("unchecked")
    private static List<String> organizationLeagueIds(Map<String, Object> notification) {
        Map<String, Object> league = (Map<String, Object>) notification.get("community");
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
        return new LeagueTestFixtures(admin).createOrganization(name);
    }

    private Long createLeague(HttpGraphQlTester admin, String orgId, String name, String visibility) {
        return Long.parseLong(new LeagueTestFixtures(admin).createLeague(orgId, name, visibility));
    }

    private Long createSeason(HttpGraphQlTester admin, Long leagueId) {
        return Long.parseLong(new LeagueTestFixtures(admin).createSeason(leagueId.toString(), "2026"));
    }

    private Long createLeagueTeam(HttpGraphQlTester admin, Long seasonId, String name) {
        return Long.parseLong(new LeagueTestFixtures(admin).createTeam(seasonId.toString(), name));
    }

    private Long createScheduledGame(HttpGraphQlTester admin, Long seasonId, Long homeTeamId, Long awayTeamId) {
        return Long.parseLong(admin.document("""
                        mutation { createScheduledGame(input: {
                          seasonId: "%d",
                          homeTeamId: "%d", awayTeamId: "%d",
                          localStart: "2026-06-01T14:00"
                        }) {
                          ... on CreateScheduledGameResponse { game { id } }
                        } }
                        """.formatted(seasonId, homeTeamId, awayTeamId))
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

    private void reportWithScore(HttpGraphQlTester tester, Long gameId) {
        List<Long> sideIds = rosters.sidesOf(gameId);
        String report = LeagueTestFixtures.report(gameId, sideIds.get(0), 90, sideIds.get(1), 80);
        tester.document("mutation { " + report + " { __typename } }")
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse");
    }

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
