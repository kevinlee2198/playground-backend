package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(OutputCaptureExtension.class)
class SelfJoinAcrossABlockIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String ADD_USER = "addUserToTeamInstance";
    private static final String ADD_USERS = "addUsersToTeamInstance";
    private static final String ADD_PARTICIPANT = "addGameParticipant";
    private static final String ADD_PARTICIPANTS = "addGameParticipants";
    private static final Refusal FORBIDDEN =
            new Refusal("You do not have permission to access this resource.", "FORBIDDEN");
    private static final Pattern LOG_LINE_PREFIX = Pattern.compile("^.*?\\[uid:[^\\]]*\\] \\S+ - ");

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameParticipantService gameParticipantService;

    private Account owner;
    private Account joiner;

    @BeforeEach
    void provisionAccounts() {
        owner = account("sjb-owner");
        joiner = account("sjb-joiner");
    }

    @Test
    void loopClosed_joinBlockOwnerRemovedByHandle_rejoinRefused_nothingWritten() {
        assertLoopClosed(joiner, owner);
    }

    @Test
    void loopClosed_ownerBlockedJoiner_rejoinRefused() {
        assertLoopClosed(owner, joiner);
    }

    @Test
    void joinerInABlockWithAnEditor_refused_bothDirections() {
        String gameId = plannedGame("basketball", "FIVE_ON_FIVE", "PUBLIC");
        String teamId = addTeam(gameId, "Away");
        Account editor = account("sjb-editor");
        addEditor(gameId, editor);
        Account blockedByEditor = account("sjb-blocked-by-editor");
        block(joiner, editor);
        block(editor, blockedByEditor);

        assertRefused(selfJoin(joiner, teamId), ADD_USER);
        assertRefused(selfJoin(blockedByEditor, teamId), ADD_USER);
        assertThat(rosterOf(teamId).isEmpty()).as("nothing written").isTrue();
    }

    @Test
    void leagueGame_joinerInABlockWithALeagueAdmin_refused() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        LeagueGame game = leagueGame(leagues);
        Account admin = account("sjb-league-admin");
        leagues.addMember(game.leagueId(), admin.tester(), admin.id());
        leagues.promoteToAdmin(game.leagueId(), admin.id());
        Account bystander = account("sjb-league-bystander");
        block(joiner, admin);

        assertRefused(selfJoin(joiner, game.homeId()), ADD_USER);
        assertJoined(bystander, game.homeId());
        assertThat(rosterOf(game.homeId()).contains(joiner.id()))
                .as("the joiner is not on the team")
                .isFalse();
    }

    @Test
    void groupGame_madePublic_joinerInABlockWithAGroupAdmin_refused() {
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Self Join Pickup");
        String seriesId = groups.createGameSeries(groupId);
        Account admin = account("sjb-group-admin");
        groups.addGroupMember(groupId, admin.id());
        groups.promoteToGroupAdmin(groupId, admin.id());
        String teamId = addTeam(publicGameFromSeries(seriesId), "Away");
        Account bystander = account("sjb-group-bystander");
        block(admin, joiner);

        assertRefused(selfJoin(joiner, teamId), ADD_USER);
        assertJoined(bystander, teamId);
        assertThat(rosterOf(teamId).contains(joiner.id()))
                .as("the joiner is not on the team")
                .isFalse();
    }

    @Test
    void leagueGame_joinerInABlockWithAnOrganizationAdminOutsideTheLeague_refused_rosterUnchanged() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        LeagueGame game = leagueGame(leagues);
        Account organizationAdmin = account("sjb-organization-admin");
        leagues.addOrgAdmin(game.organizationId(), organizationAdmin.id());
        assertThat(leagueMembershipRows(game.leagueId(), organizationAdmin))
                .as("the organization admin is not a league member")
                .isZero();
        Account bystander = account("sjb-organization-bystander");
        block(organizationAdmin, joiner);
        List<Long> rosterBefore = rosterOf(game.homeId());

        assertRefused(selfJoin(joiner, game.homeId()), ADD_USER);
        assertThat(rosterOf(game.homeId()).equals(rosterBefore))
                .as("the roster is unchanged")
                .isTrue();
        assertJoined(bystander, game.homeId());
    }

    @Test
    void leagueGame_leagueAdminWhoLeft_inABlockWithTheJoiner_joinSucceeds() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        LeagueGame game = leagueGame(leagues);
        Account departed = account("sjb-departed-league-admin");
        leagues.addMember(game.leagueId(), departed.tester(), departed.id());
        leagues.promoteToAdmin(game.leagueId(), departed.id());
        assertThat(mutationTypename(departed, "leaveLeague(leagueId: %s)".formatted(game.leagueId())))
                .isEqualTo("LeaveLeagueResponse");
        assertThat(departedAdmins("league_membership", "league_id", game.leagueId(), departed))
                .as("the admin left and kept the ADMIN role")
                .isOne();
        block(joiner, departed);

        assertJoined(joiner, game.homeId());
    }

    @Test
    void groupGame_groupAdminWhoLeft_inABlockWithTheJoiner_joinSucceeds() {
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Departed Admin Pickup");
        String seriesId = groups.createGameSeries(groupId);
        Account departed = account("sjb-departed-group-admin");
        groups.addGroupMember(groupId, departed.id());
        groups.promoteToGroupAdmin(groupId, departed.id());
        String teamId = addTeam(publicGameFromSeries(seriesId), "Away");
        assertThat(mutationTypename(departed, "leaveGroup(groupId: %s)".formatted(groupId)))
                .isEqualTo("LeaveGroupResponse");
        assertThat(departedAdmins("group_membership", "group_id", groupId, departed))
                .as("the admin left and kept the ADMIN role")
                .isOne();
        block(departed, joiner);

        assertJoined(joiner, teamId);
    }

    @Test
    void leagueGame_organizationAdminWhoLeft_inABlockWithTheJoiner_joinSucceeds() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        LeagueGame game = leagueGame(leagues);
        Account departed = account("sjb-departed-organization-admin");
        leagues.addOrgAdmin(game.organizationId(), departed.id());
        assertThat(mutationTypename(departed, "leaveOrganization(organizationId: %s)".formatted(game.organizationId())))
                .isEqualTo("LeaveOrganizationResponse");
        assertThat(departedOrganizationAdmins(game.organizationId(), departed))
                .as("the organization admin left")
                .isOne();
        assertThat(leagueMembershipRows(game.leagueId(), departed))
                .as("the organization admin is not a league member")
                .isZero();
        block(joiner, departed);

        assertJoined(joiner, game.homeId());
    }

    @Test
    void plainPlayerBlocksJoinerFirst_joinSucceeds_eachSeesTheOtherHidden() {
        Account plain = account("sjb-plain-blocker");
        assertNoShutOut(plain, joiner, plain, joiner);

        Account blockedPlain = account("sjb-plain-blocked");
        Account blockingJoiner = account("sjb-blocking-joiner");
        assertNoShutOut(blockedPlain, blockingJoiner, blockingJoiner, blockedPlain);
    }

    @Test
    void plainRosterMemberBlock_neverRefuses_teamAndSingles() {
        Account plain = account("sjb-plain-member");
        Account otherJoiner = account("sjb-other-joiner");
        String teamId = addTeam(plannedGame("basketball", "FIVE_ON_FIVE", "PUBLIC"), "Away");
        String singlesId = plannedGame("tennis", "SINGLES", "PUBLIC");
        assertJoined(plain, teamId);
        assertSinglesJoined(plain, singlesId);
        block(plain, joiner);
        block(otherJoiner, plain);

        assertJoined(joiner, teamId);
        assertJoined(otherJoiner, teamId);
        assertSinglesJoined(joiner, singlesId);
        assertThat(sidesOf(singlesId, joiner)).isOne();
    }

    @Test
    void refusal_sameErrorAsAPolicyRefusal_noIdOrName() {
        String teamId = addTeam(plannedGame("basketball", "FIVE_ON_FIVE", "PUBLIC"), "Away");
        String singlesId = plannedGame("tennis", "SINGLES", "PUBLIC");
        block(joiner, owner);
        Map<String, Object> teamRefusal = selfJoin(joiner, teamId);
        Map<String, Object> singlesRefusal = selfJoinSingles(joiner, singlesId);

        Account stranger = account("sjb-stranger");
        String loggedTeamGameId =
                loggedPublic(owner, BASKETBALL, named("Hoopers", me()), named("Rivals", guest("Ann")));
        String rivalsId = new LeagueTestFixtures(owner.tester()).teamInstanceId(loggedTeamGameId, "Rivals");
        String loggedSinglesId = loggedPublic(owner, TENNIS_SINGLES, me(), guest("Dave"));

        assertThat(refusal(teamRefusal, ADD_USER)).isEqualTo(refusal(selfJoin(stranger, rivalsId), ADD_USER));
        assertThat(refusal(singlesRefusal, ADD_PARTICIPANT))
                .isEqualTo(refusal(selfJoinSingles(stranger, loggedSinglesId), ADD_PARTICIPANT));
        List<String> names = new ArrayList<>(namesOf(owner));
        names.addAll(namesOf(joiner));
        List<Pattern> ids = List.of(idPattern(owner), idPattern(joiner));
        for (Map<String, Object> body : List.of(teamRefusal, singlesRefusal)) {
            String text = withoutLocations(body).toString();
            assertThat(names.stream().noneMatch(text::contains))
                    .as("the refusal carries no name")
                    .isTrue();
            assertThat(ids.stream().noneMatch(id -> id.matcher(text).find()))
                    .as("the refusal carries no account id")
                    .isTrue();
        }
    }

    @Test
    void refusal_logsOnlyTheFixedDenyText(CapturedOutput output) {
        String teamId = addTeam(plannedGame("basketball", "FIVE_ON_FIVE", "PUBLIC"), "Away");
        String singlesId = plannedGame("tennis", "SINGLES", "PUBLIC");
        block(joiner, owner);
        int logStart = output.getAll().length();

        assertRefused(selfJoin(joiner, teamId), ADD_USER);
        assertRefused(selfJoinSingles(joiner, singlesId), ADD_PARTICIPANT);

        String logged = output.getAll().substring(logStart);
        List<String> denied =
                logged.lines().filter(line -> line.contains("Access denied")).toList();
        assertThat(denied.size()).as("one Access denied line per refusal").isEqualTo(2);
        assertThat(denied.get(0)
                        .endsWith(
                                "Access denied at path /addUserToTeamInstance: User cannot ADD_USER on team-instance"))
                .as("the team refusal logs only the fixed deny text")
                .isTrue();
        assertThat(
                        denied.get(1)
                                .endsWith(
                                        "Access denied at path /addGameParticipant: User cannot CREATE on individual-participant"))
                .as("the singles refusal logs only the fixed deny text")
                .isTrue();
        List<String> names = new ArrayList<>(namesOf(owner));
        names.addAll(namesOf(joiner));
        assertThat(names.stream().noneMatch(logged::contains))
                .as("no log line carries a name")
                .isTrue();
        List<Pattern> ids = List.of(idPattern(owner), idPattern(joiner));
        List<String> messages = logged.lines()
                .map(line -> LOG_LINE_PREFIX.matcher(line).replaceFirst(""))
                .toList();
        assertThat(messages.stream()
                        .noneMatch(message ->
                                ids.stream().anyMatch(id -> id.matcher(message).find())))
                .as("no log message carries an account id")
                .isTrue();
    }

    @Test
    void acceptedInviteeOfAProtectedGame_inABlockWithTheOwner_refused() {
        String gameId = plannedGame("basketball", "FIVE_ON_FIVE", "PROTECTED");
        String teamId = addTeam(gameId, "Away");
        Account invitee = account("sjb-invitee");
        acceptInvitation(joiner, sendInvitation(gameId, joiner));
        acceptInvitation(invitee, sendInvitation(gameId, invitee));
        block(joiner, owner);

        assertRefused(selfJoin(joiner, teamId), ADD_USER);
        assertJoined(invitee, teamId);
        assertThat(rosterOf(teamId).contains(joiner.id()))
                .as("the blocked invitee is not on the team")
                .isFalse();
    }

    @Test
    void ownerInABlockWithTheirEditor_addsThemself_succeeds() {
        String gameId = plannedGame("basketball", "FIVE_ON_FIVE", "PUBLIC");
        String teamId = addTeam(gameId, "Home");
        Account editor = account("sjb-owners-editor");
        addEditor(gameId, editor);
        block(editor, owner);

        assertJoined(owner, teamId);
        assertThat(rosterOf(teamId).contains(owner.id()))
                .as("the owner is on the team")
                .isTrue();
    }

    @Test
    void editorInABlockWithTheOwner_addsThemself_succeeds() {
        String gameId = plannedGame("basketball", "FIVE_ON_FIVE", "PUBLIC");
        String teamId = addTeam(gameId, "Home");
        Account editor = account("sjb-blocking-editor");
        addEditor(gameId, editor);
        block(editor, owner);

        assertJoined(editor, teamId);
        assertThat(rosterOf(teamId).contains(editor.id()))
                .as("the editor is on the team")
                .isTrue();
    }

    @Test
    void leagueGame_leagueAdminInABlockWithTheOwner_addsThemself_succeeds() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        LeagueGame game = leagueGame(leagues);
        Account admin = account("sjb-blocking-league-admin");
        leagues.addMember(game.leagueId(), admin.tester(), admin.id());
        leagues.promoteToAdmin(game.leagueId(), admin.id());
        block(admin, owner);

        assertJoined(admin, game.homeId());
        assertThat(rosterOf(game.homeId()).contains(admin.id()))
                .as("the league admin is on the team")
                .isTrue();
    }

    @Test
    void groupGame_groupAdminInABlockWithTheOwner_addsThemself_succeeds() {
        GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
        String groupId = groups.createGroup("Blocking Admin Pickup");
        String seriesId = groups.createGameSeries(groupId);
        Account admin = account("sjb-blocking-group-admin");
        groups.addGroupMember(groupId, admin.id());
        groups.promoteToGroupAdmin(groupId, admin.id());
        String teamId = addTeam(publicGameFromSeries(seriesId), "Away");
        block(owner, admin);

        assertJoined(admin, teamId);
        assertThat(rosterOf(teamId).contains(admin.id()))
                .as("the group admin is on the team")
                .isTrue();
    }

    @Test
    void batchSinglesSelfAdd_inABlockWithTheOwner_sameErrorAsAPolicyRefusal_noIdOrName_nothingWritten() {
        String singlesId = plannedGame("tennis", "SINGLES", "PUBLIC");
        block(joiner, owner);
        Map<String, Object> blockRefusal = selfJoinSinglesMany(joiner, singlesId);

        Account stranger = account("sjb-batch-stranger");
        String loggedSinglesId = loggedPublic(owner, TENNIS_SINGLES, me(), guest("Dave"));

        Refusal refused = refusal(blockRefusal, ADD_PARTICIPANTS);
        assertThat(refused).isEqualTo(FORBIDDEN);
        assertThat(refused).isEqualTo(refusal(selfJoinSinglesMany(stranger, loggedSinglesId), ADD_PARTICIPANTS));
        assertThat(sidesOf(singlesId, joiner)).as("nothing written").isZero();
        String text = withoutLocations(blockRefusal).toString();
        List<String> names = new ArrayList<>(namesOf(owner));
        names.addAll(namesOf(joiner));
        assertThat(names.stream().noneMatch(text::contains))
                .as("the refusal carries no name")
                .isTrue();
        List<Pattern> ids = List.of(idPattern(owner), idPattern(joiner));
        assertThat(ids.stream().noneMatch(id -> id.matcher(text).find()))
                .as("the refusal carries no account id")
                .isTrue();
    }

    @Test
    void blockAfterJoining_playerStays_hiddenFromThatOrganizer() {
        String gameId = plannedGame("basketball", "FIVE_ON_FIVE", "PUBLIC");
        String teamId = addTeam(gameId, "Away");
        assertJoined(joiner, teamId);

        block(joiner, owner);

        assertThat(rosterOf(teamId).contains(joiner.id()))
                .as("the player stays")
                .isTrue();
        assertThat(hiddenHandle(owner, gameId, "Away")).isNotBlank();
    }

    @Test
    void memberInABlockWithTheOwner_reAddsSelfToTheirTeam_unchangedSuccess() {
        String teamId = addTeam(plannedGame("basketball", "FIVE_ON_FIVE", "PUBLIC"), "Away");
        assertJoined(joiner, teamId);
        block(joiner, owner);

        assertJoined(joiner, teamId);
        assertThat(typename(selfJoinMany(joiner, teamId), ADD_USERS)).isEqualTo("AddUsersToTeamInstanceResponse");
        assertThat(rosterOf(teamId).equals(List.of(joiner.id())))
                .as("on the roster once")
                .isTrue();
    }

    @Test
    void selfAddWaitingOnARemovalByHandle_refusedAfterTheRemovalCommits_staysOff() throws Exception {
        LeagueGame game = leagueGame(new LeagueTestFixtures(owner.tester()));
        assertJoined(joiner, game.homeId());
        block(joiner, owner);
        String handle = hiddenHandle(owner, game.gameId(), "Home");
        Long homeId = Long.parseLong(game.homeId());
        PlaygroundPrincipal removing = principal(new Caller(owner.tester(), owner.id(), "sjb-removing"));

        Map<String, Object> raced;
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "owner removes by handle",
                        () -> gameParticipantService.removeHiddenUserFromTeamInstance(homeId, handle, removing))) {
            gate.hold();
            Future<Map<String, Object>> selfAdd = pool.submit(() -> selfJoin(joiner, game.homeId()));
            gate.awaitWaiters(1);
            gate.release();
            raced = selfAdd.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertRefused(raced, ADD_USER);
        assertThat(rosterOf(game.homeId()).contains(joiner.id()))
                .as("the removed member stays off")
                .isFalse();
    }

    @Test
    void memberOfOneTeamInABlockWithTheOwner_selfAddsToTheOtherTeam_refused_staysOnTheirTeamOnly() {
        String gameId = plannedGame("basketball", "FIVE_ON_FIVE", "PUBLIC");
        String homeId = addTeam(gameId, "Home");
        String awayId = addTeam(gameId, "Away");
        assertJoined(joiner, homeId);
        block(joiner, owner);

        assertRefused(selfJoin(joiner, awayId), ADD_USER);
        assertThat(rosterOf(homeId).contains(joiner.id()))
                .as("still on their team")
                .isTrue();
        assertThat(rosterOf(awayId).contains(joiner.id()))
                .as("not on the other team")
                .isFalse();
    }

    @Test
    void singlesSideInABlockWithTheOwner_reAddsSelf_refused() {
        String singlesId = plannedGame("tennis", "SINGLES", "PUBLIC");
        assertSinglesJoined(joiner, singlesId);
        Account newcomer = account("sjb-newcomer");
        block(joiner, owner);
        block(newcomer, owner);

        Refusal reAdd = refusal(selfJoinSingles(joiner, singlesId), ADD_PARTICIPANT);

        assertThat(reAdd).isEqualTo(FORBIDDEN);
        assertThat(reAdd).isEqualTo(refusal(selfJoinSingles(newcomer, singlesId), ADD_PARTICIPANT));
        assertThat(sidesOf(singlesId, joiner)).isOne();
    }

    @Test
    void singlesSideWithNoBlock_reAddsSelf_badRequestAsToday() {
        String singlesId = plannedGame("tennis", "SINGLES", "PUBLIC");
        assertSinglesJoined(joiner, singlesId);

        Refusal reAdd = refusal(selfJoinSingles(joiner, singlesId), ADD_PARTICIPANT);

        assertThat(reAdd).isEqualTo(new Refusal("Bad request", "BAD_REQUEST"));
        assertThat(sidesOf(singlesId, joiner)).isOne();
    }

    private record LeagueGame(String organizationId, String leagueId, String gameId, String homeId) {}

    private void assertLoopClosed(Account blocker, Account blocked) {
        String gameId = plannedGame("basketball", "FIVE_ON_FIVE", "PUBLIC");
        String teamId = addTeam(gameId, "Away");
        assertJoined(joiner, teamId);
        block(blocker, blocked);
        String handle = hiddenHandle(owner, gameId, "Away");
        assertThat(typename(removeByHandle(owner, teamId, handle), "removeHiddenUserFromTeamInstance"))
                .isEqualTo("RemoveHiddenUserFromTeamInstanceResponse");

        assertRefused(selfJoin(joiner, teamId), ADD_USER);
        assertRefused(selfJoinMany(joiner, teamId), ADD_USERS);
        assertThat(rosterOf(teamId).isEmpty()).as("nothing written").isTrue();
    }

    private void assertNoShutOut(Account firstOn, Account secondOn, Account blocker, Account blocked) {
        String gameId = plannedGame("basketball", "FIVE_ON_FIVE", "PUBLIC");
        String teamId = addTeam(gameId, "Away");
        assertJoined(firstOn, teamId);
        block(blocker, blocked);

        assertJoined(secondOn, teamId);
        assertThat(hiddenHandle(firstOn, gameId, "Away")).isNotBlank();
        assertThat(hiddenHandle(secondOn, gameId, "Away")).isNotBlank();
    }

    private LeagueGame leagueGame(LeagueTestFixtures leagues) {
        String organizationId = leagues.createOrganization("Self Join Org");
        String leagueId = leagues.createLeague(organizationId, "Self Join League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        String awayTeamId = leagues.createTeam(seasonId, "Away");
        String gameId = leagues.scheduleGame(
                leagueId,
                seasonId,
                homeTeamId,
                awayTeamId,
                "PUBLIC",
                Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
        return new LeagueGame(organizationId, leagueId, gameId, leagues.teamInstanceId(gameId, "Home"));
    }

    private String publicGameFromSeries(String seriesId) {
        String gameId = gameFromSeries(owner, seriesId);
        assertThat(mutationTypename(owner, "updateGame(input: { id: %s, visibility: PUBLIC })".formatted(gameId)))
                .isEqualTo("UpdateGameResponse");
        return gameId;
    }

    private String plannedGame(String sport, String format, String visibility) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { %s: { startDate: \"2026-04-01T18:00:00Z\", metadata: { format: %s }, visibility: %s } })"
                        .formatted(sport, format, visibility),
                "... on CreateGameResponse { game { id } }");
        assertThat(created.get("__typename")).isEqualTo("CreateGameResponse");
        return (String) map(created.get("game")).get("id");
    }

    private String addTeam(String gameId, String name) {
        Map<String, Object> payload = mutation(
                owner,
                "addGameParticipant(input: { teamInstance: { gameId: %s, name: \"%s\" } })".formatted(gameId, name),
                "... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }");
        assertThat(payload.get("__typename")).isEqualTo("AddGameParticipantResponse");
        return (String) map(payload.get("participant")).get("id");
    }

    private void addEditor(String gameId, Account editor) {
        assertThat(mutationTypename(
                        owner, "addGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, editor.id())))
                .isEqualTo("AddGameEditorResponse");
    }

    private String sendInvitation(String gameId, Account invitee) {
        Map<String, Object> sent = mutation(
                owner,
                "sendGameInvitation(input: { gameId: %s, userId: %s })".formatted(gameId, invitee.id()),
                "... on SendGameInvitationResponse { invitation { id } }");
        assertThat(sent.get("__typename")).isEqualTo("SendGameInvitationResponse");
        return (String) map(sent.get("invitation")).get("id");
    }

    private static void acceptInvitation(Account invitee, String invitationId) {
        assertThat(mutationTypename(
                        invitee, "acceptGameInvitation(input: { invitationId: %s })".formatted(invitationId)))
                .isEqualTo("AcceptGameInvitationResponse");
    }

    private static void assertJoined(Account caller, String teamId) {
        assertThat(typename(selfJoin(caller, teamId), ADD_USER)).isEqualTo("AddUserToTeamInstanceResponse");
    }

    private static void assertSinglesJoined(Account caller, String gameId) {
        assertThat(typename(selfJoinSingles(caller, gameId), ADD_PARTICIPANT)).isEqualTo("AddGameParticipantResponse");
    }

    private static void assertRefused(Map<String, Object> body, String field) {
        assertThat(refusal(body, field)).isEqualTo(FORBIDDEN);
    }

    private long leagueMembershipRows(String leagueId, Account account) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM league_membership WHERE league_id = ? AND user_id = ?",
                Long.class,
                Long.parseLong(leagueId),
                account.id());
    }

    private long departedAdmins(String membershipTable, String parentColumn, String parentId, Account admin) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM %s WHERE %s = ? AND user_id = ? AND role = 'ADMIN' AND departed_at IS NOT NULL"
                        .formatted(membershipTable, parentColumn),
                Long.class,
                Long.parseLong(parentId),
                admin.id());
    }

    private long departedOrganizationAdmins(String organizationId, Account admin) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM organization_admin WHERE organization_id = ? AND user_id = ?"
                        + " AND departed_at IS NOT NULL",
                Long.class,
                Long.parseLong(organizationId),
                admin.id());
    }

    private long sidesOf(String gameId, Account player) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM individual_participant WHERE game_id = ? AND user_id = ?",
                Long.class,
                Long.parseLong(gameId),
                player.id());
    }

    private static Map<String, Object> selfJoin(Account caller, String teamId) {
        return body(
                caller,
                "mutation { addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s }) { __typename } }"
                        .formatted(teamId, caller.id()));
    }

    private static Map<String, Object> selfJoinMany(Account caller, String teamId) {
        return body(
                caller,
                "mutation { addUsersToTeamInstance(input: { teamInstanceId: %s, userIds: [%s] }) { __typename } }"
                        .formatted(teamId, caller.id()));
    }

    private static Map<String, Object> selfJoinSingles(Account caller, String gameId) {
        return body(
                caller,
                "mutation { addGameParticipant(input: { individual: { gameId: %s, userId: %s } }) { __typename } }"
                        .formatted(gameId, caller.id()));
    }

    private static Map<String, Object> selfJoinSinglesMany(Account caller, String gameId) {
        return body(
                caller,
                "mutation { addGameParticipants(input: { individuals: { gameId: %s, userIds: [%s] } }) { __typename } }"
                        .formatted(gameId, caller.id()));
    }
}
