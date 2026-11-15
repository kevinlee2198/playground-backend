package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.GROUP_SHARE_LOCK;
import static com.wilton.playground.integration.ArchiveRaceSupport.GROUP_UPDATE;
import static com.wilton.playground.integration.ArchiveRaceSupport.LEAGUE_SHARE_LOCK;
import static com.wilton.playground.integration.ArchiveRaceSupport.LEAGUE_UPDATE;
import static com.wilton.playground.integration.ArchiveRaceSupport.ORGANIZATION_SHARE_LOCK;
import static com.wilton.playground.integration.ArchiveRaceSupport.ORGANIZATION_UPDATE;
import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static com.wilton.playground.integration.ArchiveRaceSupport.withoutWaiting;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.service.LeagueMembershipService;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.AddOrganizationAdminRequest;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.InvitationService;
import com.wilton.playground.league.shared.service.InviteLinkService;
import com.wilton.playground.league.shared.service.dto.AcceptInvitationRequest;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkRequest;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import com.wilton.playground.league.shared.service.dto.InvitationRecipient;
import com.wilton.playground.league.shared.service.dto.SendInvitationsRequest;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Pins through the real services that a join (or creation) and an archive of the same League, Group or
 * Organization serialize on the owner row, in both orders, and never deadlock. A holder runs one real service call
 * in a transaction the test keeps open; the waiter goes through GraphQL. Each test proves its interleaving with
 * {@link GameRowLockGate#awaitWaiterOn}: a join behind an archive blocks on the owner's {@code for share}, an
 * archive behind a join on its own {@code update} of the owner row, never on a child row. Only then is the holder
 * committed.
 */
class ArchiveJoinRaceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LeagueService leagueService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private LeagueMembershipService leagueMembershipService;

    @Autowired
    private InvitationService invitationService;

    @Autowired
    private InviteLinkService inviteLinkService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Caller admin;
    private Caller joiner;
    private Caller second;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;

    @BeforeEach
    void setUp() {
        admin = provisioned("ajr-admin");
        joiner = provisioned("ajr-joiner");
        second = provisioned("ajr-second");
        leagues = new LeagueTestFixtures(admin.tester());
        groups = new GroupTestFixtures(admin.tester());
    }

    // ============================================================================
    // Archive in flight: the join waits on the owner's share lock, then refuses
    // ============================================================================

    @Test
    void archiveInFlight_accept_waitsThenGetsOwnerArchived_noMembership() throws Exception {
        Long leagueId = newLeague("Accept Race");
        Long invitationId = sendInvitation("leagueId", leagueId, joiner);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + leagueId,
                () -> leagueService.archiveLeague(leagueId, principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(joiner, "acceptInvitation(input: { invitationId: \"%d\" })".formatted(invitationId)));

        assertThat(answer).isEqualTo("InvitationOwnerArchivedError");
        assertThat(userRows("league_membership", "league_id", leagueId, joiner)).isZero();
        assertThat(userRows("league_player", "league_id", leagueId, joiner)).isZero();
        assertThat(invitationStatus(invitationId)).isEqualTo("REVOKED");
    }

    @Test
    void archiveInFlight_redeemCapped_waitsThenGetsOwnerArchived_usesUnchanged() throws Exception {
        Long groupId = newGroup("Capped Race");
        String token = leagues.createInviteLinkToken("groupId", groupId.toString(), 5);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveGroup " + groupId,
                () -> groupService.archiveGroup(groupId, principal(admin)),
                GROUP_SHARE_LOCK,
                () -> typename(joiner, redeem(token)));

        assertThat(answer).isEqualTo("InvitationOwnerArchivedError");
        Map<String, Object> link = link(token);
        assertThat(link).containsEntry("uses_remaining", 5);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from invite_link_redemption where invite_link_id = ?",
                        Integer.class,
                        link.get("id")))
                .isZero();
        assertThat(userRows("group_membership", "group_id", groupId, joiner)).isZero();
    }

    @Test
    void archiveInFlight_addLeagueMember_waitsThenGetsLeagueArchived() throws Exception {
        Long leagueId = newLeague("Add Race");

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + leagueId,
                () -> leagueService.archiveLeague(leagueId, principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(
                        admin,
                        "addLeagueMember(input: { leagueId: \"%d\", recipient: { userId: \"%d\" } })"
                                .formatted(leagueId, joiner.id())));

        assertThat(answer).isEqualTo("LeagueArchivedError");
        assertThat(userRows("league_membership", "league_id", leagueId, joiner)).isZero();
    }

    @Test
    void archiveInFlight_createInviteLink_waitsThenGetsLeagueArchived() throws Exception {
        Long leagueId = newLeague("Link Race");
        leagues.createInviteLinkToken("leagueId", leagueId.toString());
        int linksBefore = ownerRows("invite_link", "LEAGUE", leagueId);
        assertThat(linksBefore).isOne();

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + leagueId,
                () -> leagueService.archiveLeague(leagueId, principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(admin, "createInviteLink(input: { owner: { leagueId: \"%d\" } })".formatted(leagueId)));

        assertThat(answer).isEqualTo("LeagueArchivedError");
        assertThat(ownerRows("invite_link", "LEAGUE", leagueId)).isEqualTo(linksBefore);
    }

    @Test
    void archiveInFlight_sendInvitations_waitsThenGetsLeagueArchived_noNewSentRow() throws Exception {
        Long leagueId = newLeague("Send Race");

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + leagueId,
                () -> leagueService.archiveLeague(leagueId, principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(
                        admin,
                        "sendInvitations(input: { owner: { leagueId: \"%d\" }, recipients: [{ userId: \"%d\" }] })"
                                .formatted(leagueId, joiner.id())));

        assertThat(answer).isEqualTo("LeagueArchivedError");
        assertThat(ownerRows("invitation", "LEAGUE", leagueId)).isZero();
    }

    @Test
    void archiveInFlight_resend_waitsThenGetsLeagueArchived() throws Exception {
        Long leagueId = newLeague("Resend Race");
        Long invitationId = sendInvitation("leagueId", leagueId, joiner);
        OffsetDateTime expiresAt = expiresAt(invitationId);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveLeague " + leagueId,
                () -> leagueService.archiveLeague(leagueId, principal(admin)),
                LEAGUE_SHARE_LOCK,
                () -> typename(admin, "resendInvitation(invitationId: \"%d\")".formatted(invitationId)));

        assertThat(answer).isEqualTo("LeagueArchivedError");
        assertThat(invitationStatus(invitationId)).isEqualTo("REVOKED");
        assertThat(expiresAt(invitationId)).isEqualTo(expiresAt);
    }

    @Test
    void archiveInFlight_addOrganizationAdmin_waitsThenGetsOrganizationArchived() throws Exception {
        Long orgId = Long.parseLong(leagues.createOrganization("Admin Race Org"));

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveOrganization " + orgId,
                () -> organizationService.archiveOrganization(orgId, principal(admin)),
                ORGANIZATION_SHARE_LOCK,
                () -> typename(
                        admin,
                        "addOrganizationAdmin(input: { organizationId: \"%d\", recipient: { userId: \"%d\" } })"
                                .formatted(orgId, joiner.id())));

        assertThat(answer).isEqualTo("OrganizationArchivedError");
        assertThat(userRows("organization_admin", "organization_id", orgId, joiner))
                .isZero();
    }

    @Test
    void archiveInFlight_createLeague_waitsThenGetsOrganizationArchived() throws Exception {
        Long orgId = Long.parseLong(leagues.createOrganization("Create Race Org"));

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "archiveOrganization " + orgId,
                () -> organizationService.archiveOrganization(orgId, principal(admin)),
                ORGANIZATION_SHARE_LOCK,
                () -> typename(admin, """
                        createLeague(input: {
                          organizationId: "%d", name: "Late League", sportType: BASKETBALL,
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } },
                          visibility: UNLISTED, timezone: "America/New_York"
                        })""".formatted(orgId)));

        assertThat(answer).isEqualTo("OrganizationArchivedError");
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from league where organization_id = ?", Integer.class, orgId))
                .isZero();
    }

    // ============================================================================
    // Join in flight: the archive waits on its owner-row update, then revokes what is left
    // ============================================================================

    /**
     * The accept's invitation write is still unflushed when the archive queues, so it is flushed at the holder's
     * commit while the archive waits. Archive revoking before it locks the owner would deadlock here.
     */
    @Test
    void acceptInFlight_archiveWaits_thenRevokesTheRest_noDeadlock() throws Exception {
        Long leagueId = newLeague("Accept First");
        Long accepted = sendInvitation("leagueId", leagueId, joiner);
        Long pending = sendInvitation("leagueId", leagueId, second);
        String token = leagues.createInviteLinkToken("leagueId", leagueId.toString());

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "acceptInvitation " + accepted,
                () -> invitationService.acceptInvitation(
                        new AcceptInvitationRequest(accepted, null), principal(joiner)),
                LEAGUE_UPDATE,
                () -> typename(admin, archiveLeague(leagueId)));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse");
        assertThat(ownerStatus("league", leagueId)).isEqualTo("ARCHIVED");
        assertThat(invitationStatus(accepted)).isEqualTo("ACCEPTED");
        assertThat(activeRows("league_membership", "league_id", leagueId, joiner))
                .isOne();
        assertThat(invitationStatus(pending)).isEqualTo("REVOKED");
        assertRevokedByArchive(link(token));
    }

    @Test
    void redeemInFlight_archiveWaits_memberJoinedBeforeArchive() throws Exception {
        Long groupId = newGroup("Redeem First");
        String token = leagues.createInviteLinkToken("groupId", groupId.toString(), 5);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "redeemInviteLink",
                () -> inviteLinkService.redeemInviteLink(token, principal(joiner)),
                GROUP_UPDATE,
                () -> typename(admin, "archiveGroup(groupId: \"%d\")".formatted(groupId)));

        assertThat(answer).isEqualTo("ArchiveGroupResponse");
        assertThat(ownerStatus("casual_group", groupId)).isEqualTo("ARCHIVED");
        assertThat(activeRows("group_membership", "group_id", groupId, joiner)).isOne();
        Map<String, Object> link = link(token);
        assertThat(link).containsEntry("uses_remaining", 4);
        assertRevokedByArchive(link);
    }

    /** The send replaces the joiner's prior SENT row; the archive then revokes both new rows. */
    @Test
    void sendInvitationsInFlight_archiveWaits_thenRevokesTheNewInvitations() throws Exception {
        Long leagueId = newLeague("Send First");
        Long prior = sendInvitation("leagueId", leagueId, joiner);
        SendInvitationsRequest request = new SendInvitationsRequest(
                OwnerType.LEAGUE,
                leagueId,
                List.of(new InvitationRecipient(joiner.id(), null), new InvitationRecipient(second.id(), null)),
                null);

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "sendInvitations " + leagueId,
                () -> invitationService.sendInvitations(request, principal(admin)),
                LEAGUE_UPDATE,
                () -> typename(admin, archiveLeague(leagueId)));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse");
        List<Map<String, Object>> invitations = jdbcTemplate.queryForList(
                "select id, invitee_user_id, status from invitation where owner_type = 'LEAGUE' and owner_id = ?",
                leagueId);
        assertThat(invitations).hasSize(3).allSatisfy(row -> assertThat(row).containsEntry("status", "REVOKED"));
        assertThat(invitations)
                .extracting(row -> row.get("invitee_user_id"))
                .containsExactlyInAnyOrder(joiner.id(), joiner.id(), second.id());
        assertThat(invitations).extracting(row -> row.get("id")).contains(prior);
    }

    @Test
    void addMemberInFlight_archiveWaits_memberStaysActive() throws Exception {
        Long leagueId = newLeague("Add First");

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "addMember " + leagueId,
                () -> leagueMembershipService.addMember(leagueId, joiner.id(), LeagueRole.MEMBER, principal(admin)),
                LEAGUE_UPDATE,
                () -> typename(admin, archiveLeague(leagueId)));

        assertThat(answer).isEqualTo("ArchiveLeagueResponse");
        assertThat(ownerStatus("league", leagueId)).isEqualTo("ARCHIVED");
        assertThat(activeRows("league_membership", "league_id", leagueId, joiner))
                .isOne();
    }

    @Test
    void createInviteLinkInFlight_archiveWaits_thenRevokesTheNewLink() throws Exception {
        Long groupId = newGroup("Link First");

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "createInviteLink " + groupId,
                () -> inviteLinkService.createInviteLink(
                        new CreateInviteLinkRequest(OwnerType.GROUP, groupId, null, null), principal(admin)),
                GROUP_UPDATE,
                () -> typename(admin, "archiveGroup(groupId: \"%d\")".formatted(groupId)));

        assertThat(answer).isEqualTo("ArchiveGroupResponse");
        List<Map<String, Object>> links = jdbcTemplate.queryForList(
                "select revoked_at, revoked_by_id from invite_link where owner_type = 'GROUP' and owner_id = ?",
                groupId);
        assertThat(links).singleElement().satisfies(this::assertRevokedByArchive);
    }

    @Test
    void addOrganizationAdminInFlight_archiveWaits_adminStaysAdded() throws Exception {
        Long orgId = Long.parseLong(leagues.createOrganization("Admin First Org"));

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "addOrganizationAdmin " + orgId,
                () -> organizationService.addOrganizationAdmin(
                        new AddOrganizationAdminRequest(orgId, joiner.id(), null), principal(admin)),
                ORGANIZATION_UPDATE,
                () -> typename(admin, "archiveOrganization(organizationId: \"%d\")".formatted(orgId)));

        assertThat(answer).isEqualTo("ArchiveOrganizationResponse");
        assertThat(userRows("organization_admin", "organization_id", orgId, joiner))
                .isOne();
        assertThat(jdbcTemplate.queryForObject(
                        "select archived_at is not null from organization where id = ?", Boolean.class, orgId))
                .isTrue();
    }

    @Test
    void createLeagueInFlight_archiveWaits_leagueIsCreated() throws Exception {
        Long orgId = Long.parseLong(leagues.createOrganization("League First Org"));
        CreateLeagueRequest request = new CreateLeagueRequest(
                orgId,
                "First League",
                SportType.BASKETBALL,
                null,
                null,
                LeagueVisibility.UNLISTED,
                "America/New_York",
                new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));

        String answer = waiterBehind(
                transactionManager,
                jdbcTemplate,
                "createLeague " + orgId,
                () -> leagueService.createLeague(request, principal(admin)),
                ORGANIZATION_UPDATE,
                () -> typename(admin, "archiveOrganization(organizationId: \"%d\")".formatted(orgId)));

        assertThat(answer).isEqualTo("ArchiveOrganizationResponse");
        assertThat(jdbcTemplate.queryForList("select status from league where organization_id = ?", orgId))
                .singleElement()
                .satisfies(row -> assertThat(row).containsEntry("status", "ACTIVE"));
        assertThat(jdbcTemplate.queryForObject(
                        "select archived_at is not null from organization where id = ?", Boolean.class, orgId))
                .isTrue();
    }

    // ============================================================================
    // Joins share the lock: they never wait for each other, even past a queued archive
    // ============================================================================

    /**
     * A second join's share lock is compatible with the first join's, so it passes the archive queued behind the
     * first and commits while the owner is still ACTIVE. The archive then revokes the link it used.
     */
    @Test
    void joinArrivesWhileArchiveQueued_joinsWithoutWaiting_archiveThenRevokes() throws Exception {
        Long leagueId = newLeague("Overtake");
        String token = leagues.createInviteLinkToken("leagueId", leagueId.toString());

        String archiveAnswer;
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "redeem J1",
                        () -> inviteLinkService.redeemInviteLink(token, principal(joiner)))) {
            gate.hold();
            Future<String> archive = pool.submit(() -> typename(admin, archiveLeague(leagueId)));
            gate.awaitWaiterOn(LEAGUE_UPDATE);

            String secondJoin = withoutWaiting(pool.submit(() -> typename(second, redeem(token))), "J2's redeem");

            assertThat(secondJoin).isEqualTo("RedeemInviteLinkResponse");
            assertThat(archive).isNotDone();
            gate.awaitWaiterOn(LEAGUE_UPDATE);
            gate.release();
            archiveAnswer = archive.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(archiveAnswer).isEqualTo("ArchiveLeagueResponse");
        assertThat(activeRows("league_membership", "league_id", leagueId, joiner))
                .isOne();
        assertThat(activeRows("league_membership", "league_id", leagueId, second))
                .isOne();
        assertRevokedByArchive(link(token));
    }

    @Test
    void joinInFlight_secondJoinDoesNotWait() throws Exception {
        Long groupId = newGroup("Two Joins");
        String token = leagues.createInviteLinkToken("groupId", groupId.toString());

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "redeem A",
                        () -> inviteLinkService.redeemInviteLink(token, principal(joiner)))) {
            gate.hold();

            String secondJoin = withoutWaiting(pool.submit(() -> typename(second, redeem(token))), "B's redeem");

            assertThat(secondJoin).isEqualTo("RedeemInviteLinkResponse");
            gate.release();
        }

        assertThat(activeRows("group_membership", "group_id", groupId, joiner)).isOne();
        assertThat(activeRows("group_membership", "group_id", groupId, second)).isOne();
    }

    // ============================================================================
    // Concurrent redeems of a capped link: each consumes one use, and the cap holds
    // ============================================================================

    /**
     * Both redeemers load the link, then queue on the owner's share lock behind a holder of the league row, so each
     * decrements a link it loaded before the other committed.
     */
    @Test
    void twoConcurrentRedeemers_eachConsumeOneUse_andTheCapHolds() throws Exception {
        Long leagueId = newLeague("Cap Race");
        String token = leagues.createInviteLinkToken("leagueId", leagueId.toString(), 2);
        Caller third = provisioned("ajr-third");

        List<Map<String, Object>> answers = redeemsQueuedOnLeague(leagueId, token, joiner, second);

        assertThat(answers)
                .allSatisfy(answer -> assertThat(answer)
                        .containsEntry("__typename", "RedeemInviteLinkResponse")
                        .containsEntry("alreadyMember", false));
        assertThat(useCounts(token)).containsEntry("uses_remaining", 0).containsEntry("redemptions", 2L);
        assertThat(answers)
                .extracting(answer -> (Object) ((Map<?, ?>) answer.get("inviteLink")).get("usesRemaining"))
                .containsExactlyInAnyOrder(1, 0);

        assertThat(typename(third, redeem(token))).isEqualTo("InviteLinkExhaustedError");
        assertThat(userRows("league_membership", "league_id", leagueId, third)).isZero();
    }

    /**
     * A double submit: the same user's two redeems overlap the same way, and only one of them uses the link. Both
     * answer as a member: the league is UNLISTED, so only a member can read the link's owner.
     */
    @Test
    void sameUserRedeemsTwiceAtOnce_usesOneUse_andIsAlreadyMemberOnTheOther() throws Exception {
        Long leagueId = newLeague("Double Submit");
        String token = leagues.createInviteLinkToken("leagueId", leagueId.toString(), 3);

        List<Map<String, Object>> answers = redeemsQueuedOnLeague(leagueId, token, joiner, joiner);

        assertThat(answers)
                .allSatisfy(answer -> assertThat(answer).containsEntry("__typename", "RedeemInviteLinkResponse"));
        assertThat(useCounts(token)).containsEntry("uses_remaining", 2).containsEntry("redemptions", 1L);
        assertThat(answers).extracting(answer -> answer.get("alreadyMember")).containsExactlyInAnyOrder(false, true);
        assertThat(answers)
                .extracting(answer -> ((Map<?, ?>) answer.get("inviteLink")).get("owner"))
                .doesNotContainNull();
        assertThat(answers)
                .extracting(answer -> (Object) ((Map<?, ?>) answer.get("inviteLink")).get("usesRemaining"))
                .containsExactly(2, 2);
        assertThat(activeRows("league_membership", "league_id", leagueId, joiner))
                .isOne();
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    /**
     * Holds the league row, sends {@code a}'s then {@code b}'s redeem, proves both queue on the owner's share lock
     * behind it, then commits the holder and returns their answers in that order.
     */
    private List<Map<String, Object>> redeemsQueuedOnLeague(Long leagueId, String token, Caller a, Caller b)
            throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "league " + leagueId,
                        () -> jdbcTemplate.queryForObject(
                                "select id from league where id = ? for update", Long.class, leagueId))) {
            gate.hold();
            Future<Map<String, Object>> firstRedeem = pool.submit(() -> redeemAnswer(a, token));
            Future<Map<String, Object>> secondRedeem = pool.submit(() -> redeemAnswer(b, token));
            gate.awaitWaitersOn(LEAGUE_SHARE_LOCK, 2);
            gate.release();
            return List.of(
                    firstRedeem.get(WAITER_SECONDS, TimeUnit.SECONDS),
                    secondRedeem.get(WAITER_SECONDS, TimeUnit.SECONDS));
        }
    }

    /**
     * The caller's {@code redeemInviteLink} answer: its {@code __typename}, {@code alreadyMember}, and the link's uses
     * and owner.
     */
    private static Map<String, Object> redeemAnswer(Caller caller, String token) {
        return caller.tester()
                .document("mutation { " + redeem(token) + " { __typename ... on RedeemInviteLinkResponse {"
                        + " alreadyMember inviteLink { usesRemaining owner { __typename } } } } }")
                .execute()
                .path("redeemInviteLink")
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    private static String archiveLeague(Long leagueId) {
        return "archiveLeague(leagueId: \"%d\")".formatted(leagueId);
    }

    private static String redeem(String token) {
        return "redeemInviteLink(input: { token: \"%s\" })".formatted(token);
    }

    private Long newLeague(String name) {
        return Long.parseLong(leagues.createLeague(leagues.createOrganization(name + " Org"), name, "UNLISTED"));
    }

    private Long newGroup(String name) {
        return Long.parseLong(groups.createGroup(name));
    }

    /** Sends one invitation to {@code invitee} through GraphQL while the owner is active. */
    private Long sendInvitation(String ownerField, Long ownerId, Caller invitee) {
        return Long.parseLong(admin.tester()
                .document("""
                        mutation { sendInvitations(input: {
                          owner: { %s: "%d" }, recipients: [{ userId: "%d" }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(ownerField, ownerId, invitee.id()))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get());
    }

    private void assertRevokedByArchive(Map<String, Object> link) {
        assertThat(link.get("revoked_at")).isNotNull();
        assertThat(link.get("revoked_by_id")).isNull();
    }

    private Map<String, Object> link(String token) {
        return jdbcTemplate.queryForMap("select * from invite_link where token = ?", token);
    }

    /**
     * The link's {@code uses_remaining} and {@code redemptions} count. Only these two columns: a failure prints them,
     * and the token must not appear in test output.
     */
    private Map<String, Object> useCounts(String token) {
        return jdbcTemplate.queryForMap(
                "select uses_remaining, (select count(*) from invite_link_redemption r where r.invite_link_id = l.id)"
                        + " as redemptions from invite_link l where token = ?",
                token);
    }

    private String invitationStatus(Long invitationId) {
        return jdbcTemplate.queryForObject("select status from invitation where id = ?", String.class, invitationId);
    }

    private OffsetDateTime expiresAt(Long invitationId) {
        return jdbcTemplate.queryForObject(
                "select expires_at from invitation where id = ?", OffsetDateTime.class, invitationId);
    }

    /** {@code table} is always a literal in this class. */
    private String ownerStatus(String table, Long id) {
        return jdbcTemplate.queryForObject("select status from " + table + " where id = ?", String.class, id);
    }

    /** Rows of {@code table} for the owner; {@code table} is always a literal in this class. */
    private int ownerRows(String table, String ownerType, Long ownerId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from " + table + " where owner_type = ? and owner_id = ?",
                Integer.class,
                ownerType,
                ownerId);
    }

    /** The user's rows for the owner, departed or not; {@code table} and {@code column} are literals here. */
    private int userRows(String table, String column, Long ownerId, Caller user) {
        return jdbcTemplate.queryForObject(
                "select count(*) from " + table + " where " + column + " = ? and user_id = ?",
                Integer.class,
                ownerId,
                user.id());
    }

    /** The user's active memberships of the owner; {@code table} and {@code column} are literals here. */
    private int activeRows(String table, String column, Long ownerId, Caller user) {
        return jdbcTemplate.queryForObject(
                "select count(*) from " + table + " where " + column + " = ? and user_id = ? and departed_at is null",
                Integer.class,
                ownerId,
                user.id());
    }

    private Caller provisioned(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        provisionUser(tester);
        return new Caller(tester, getCurrentUserId(tester), sub);
    }
}
