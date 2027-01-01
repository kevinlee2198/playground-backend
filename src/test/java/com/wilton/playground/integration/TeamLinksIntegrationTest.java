package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerService;
import com.wilton.playground.league.shared.service.InviteLinkService;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.graphql.test.tester.GraphQlTester;

@ExtendWith(OutputCaptureExtension.class)
class TeamLinksIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String JOINED = "JoinByLinkResponse";
    private static final String WRONG_TOKEN = "no-such-link";
    private static final String OWN_CODE = "com.wilton.playground";

    @Autowired
    private InviteLinkService inviteLinkService;

    @Autowired
    private LeagueTeamPlayerService playerService;

    @Autowired
    private LoggingSystem loggingSystem;

    private Account admin;
    private Account captain;
    private Account member;
    private Account person;
    private Account other;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String reds;
    private String blues;
    private String captainOnReds;

    enum Ended {
        REVOKED,
        EXPIRED,
        THE_TEAM_IS_ARCHIVED,
        THE_SEASON_IS_OVER,
        THE_LEAGUE_IS_ARCHIVED,
        TAKEN_OFF_THE_TEAM,
        OUT_OF_THE_LEAGUE
    }

    enum CaptaincyEnds {
        STEPS_DOWN,
        LEAVES_THE_TEAM,
        IS_MOVED,
        LEAVES_THE_LEAGUE,
        SOMEBODY_ELSE_IS_CAPTAIN,
        ALL_CAPTAINCIES_END
    }

    @BeforeEach
    void oneTeamWithACaptain_andOneWithout() {
        admin = account("team-link-admin");
        captain = account("team-link-captain");
        member = account("team-link-member");
        person = account("team-link-person");
        other = account("team-link-other");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(null, "Hoops", "UNLISTED");
        seasonId = leagues.createSeason(leagueId);
        reds = leagues.createTeam(seasonId, "Reds");
        blues = leagues.createTeam(seasonId, "Blues");
        for (Account account : List.of(captain, member)) {
            leagues.addMember(leagueId, account.tester(), account.id());
        }
        captainOnReds = leagues.addPlayerToTeam(reds, memberIdOf(captain));
        leagues.makeCaptain(captainOnReds);
    }

    @Nested
    class Sharing {

        @Test
        void theCaptainAndTheOrganizers_shareSeeAndEndTheOneLinkOfTheTeam() {
            assertThat(mayInvite(captain)).isTrue();
            String token = sharedBy(captain);

            assertThat(sharedBy(admin).equals(token)).as("the same address").isTrue();
            assertThat(linkSeenBy(captain)).isNotNull().isEqualTo(linkSeenBy(admin));
            for (Account outsider : List.of(member, person)) {
                assertThat(mayInvite(outsider)).isFalse();
                assertThat(linkSeenBy(outsider)).isNull();
                assertThat(answer(outsider, sharing(reds))).isEqualTo(REFUSED);
                assertThat(answer(outsider, revoking(linkOf(reds)))).isEqualTo(REFUSED);
            }

            assertThat(answer(captain, revoking(linkOf(reds)))).isEqualTo("RevokeInviteLinkResponse");
            assertThat(linkSeenBy(admin)).isNull();
            assertThat(sharedBy(captain).equals(token))
                    .as("the ended address again")
                    .isFalse();
        }

        @Test
        void aCaptainSharesNothingForAnotherTeam_norForTheLeague() {
            assertThat(answer(captain, sharing(blues))).isEqualTo(REFUSED);
            assertThat(answer(captain, "shareInviteLink(in: { leagueId: %s })".formatted(leagueId)))
                    .isEqualTo(REFUSED);
        }

        @Test
        void theLinkOfTheLeague_andTheLinksOfItsTeams_standBesideEachOther() {
            String ofReds = sharedBy(admin);
            assertThat(leagueLink()).isNull();

            String ofLeague = leagues.shareInviteLink("leagueId", leagueId);
            String ofBlues = leagues.shareInviteLink("teamId", blues);

            assertThat(leagueLink()).isNotNull();
            assertThat(answer(admin, revoking(leagueLink()))).isEqualTo("RevokeInviteLinkResponse");
            assertThat(answer(person, joining(ofLeague))).isEqualTo(REFUSED);
            assertThat(answer(person, joining(ofReds))).isEqualTo(JOINED);
            assertThat(answer(other, joining(ofBlues))).isEqualTo(JOINED);
        }

        @Test
        void twoAtOnce_giveOneLink() throws Exception {
            assertThat(inQueueOrder(() -> answer(captain, sharing(reds)), () -> answer(admin, sharing(reds))))
                    .containsOnly("ShareInviteLinkResponse");
            assertThat(jdbcTemplate.queryForObject(
                            "select count(*) from invite_link where team_id = ?", Long.class, Long.valueOf(reds)))
                    .isOne();
        }
    }

    @Nested
    class Joining {

        @Test
        void putsSomebodyInTheLeagueAndOnTheTeam_andAgainChangesNothing() {
            String token = sharedBy(captain);
            assertThat(page(graphQlTester, token))
                    .hasToString("{community={name=Hoops}, team={name=Reds}, viewerIsIn=false, viewerTeam=null,"
                            + " canBeCaptain=false}");

            for (int time = 0; time < 2; time++) {
                assertThat(mutation(
                                person,
                                joining(token),
                                "... on JoinByLinkResponse { community { viewerMember { role } } team { id } }"))
                        .containsEntry("community", Map.of("viewerMember", Map.of("role", "MEMBER")))
                        .containsEntry("team", Map.of("id", reds));
            }
            assertThat(onTeam(reds)).containsExactly(captain.id(), person.id());
            assertThat(captainsOf(reds)).containsExactly(captain.id());
        }

        @Test
        void asCaptain_makesTheFirstOneCaptain_andTheNextOneAPlayer() {
            String token = leagues.shareInviteLink("teamId", blues);
            assertThat(page(person.tester(), token)).containsEntry("canBeCaptain", true);

            assertThat(answer(person, joiningAsCaptain(token))).isEqualTo(JOINED);
            assertThat(page(other.tester(), token)).containsEntry("canBeCaptain", false);
            assertThat(answer(other, joiningAsCaptain(token))).isEqualTo(JOINED);

            assertThat(onTeam(blues)).containsExactly(person.id(), other.id());
            assertThat(captainsOf(blues)).containsExactly(person.id());
            assertThat(answer(person, sharing(blues))).isEqualTo("ShareInviteLinkResponse");
        }

        @Test
        void whoStandsOnTheTeam_isToldSo_notWhoIsOnlyInItsLeagueOrOnAnotherTeam() {
            String token = sharedBy(captain);

            assertThat(page(captain.tester(), token))
                    .containsEntry("viewerIsIn", true)
                    .containsEntry("viewerTeam", null);
            assertThat(page(member.tester(), token))
                    .containsEntry("viewerIsIn", false)
                    .containsEntry("viewerTeam", null);

            String onBlues = leagues.addPlayerToTeam(blues, memberIdOf(member));
            assertThat(page(member.tester(), token))
                    .containsEntry("viewerIsIn", false)
                    .containsEntry("viewerTeam", Map.of("name", "Blues"));

            leagues.addPlayerToTeam(reds, memberIdOf(member));
            assertThat(page(member.tester(), token))
                    .as("of somebody on both teams")
                    .containsEntry("viewerIsIn", true)
                    .containsEntry("viewerTeam", null);

            leagues.removeTeamPlayer(onBlues);
            assertThat(page(member.tester(), leagues.shareInviteLink("leagueId", leagueId)))
                    .as("of the league")
                    .containsEntry("viewerIsIn", true);
        }

        @Test
        void aPlayerOfATeamWithoutACaptain_mayBecomeIt() {
            leagues.addPlayerToTeam(blues, memberIdOf(member));
            assertThat(page(member.tester(), leagues.shareInviteLink("teamId", blues)))
                    .containsEntry("viewerIsIn", true)
                    .containsEntry("canBeCaptain", true);

            assertThat(answer(member, joiningAsCaptain(leagues.shareInviteLink("teamId", blues))))
                    .isEqualTo(JOINED);

            assertThat(captainsOf(blues)).containsExactly(member.id());
            assertThat(onTeam(blues)).containsExactly(member.id());
        }

        @Test
        void somebodyOnAnotherTeamOfTheSeason_isRefused_alsoWhenThatIsInAnotherDivision() {
            LeagueTestFixtures.putInDivision(jdbcTemplate, blues, leagues.createDivision(seasonId, "B"));
            leagues.addPlayerToTeam(blues, memberIdOf(member));
            String token = sharedBy(captain);

            assertThat(page(member.tester(), token))
                    .containsEntry("viewerTeam", Map.of("name", "Blues"))
                    .containsEntry("canBeCaptain", false);
            assertThat(answer(member, joining(token))).isEqualTo(REFUSED);
            assertThat(page(captain.tester(), leagues.shareInviteLink("teamId", blues)))
                    .as("of a team without a captain")
                    .containsEntry("viewerTeam", Map.of("name", "Reds"))
                    .containsEntry("canBeCaptain", false);

            assertThat(onTeam(reds)).containsExactly(captain.id());
            assertThat(onTeam(blues)).containsExactly(member.id());
        }

        @Test
        void somebodyOnATeamOfAnotherSeason_isLetIn() {
            leagues.addPlayerToTeam(
                    leagues.createTeam(leagues.createSeason(leagueId, "Autumn"), "Greens"), memberIdOf(member));

            assertThat(answer(member, joining(sharedBy(captain)))).isEqualTo(JOINED);
        }

        @Test
        void theLinkOfTheLeague_putsNobodyOnATeam() {
            String token = leagues.shareInviteLink("leagueId", leagueId);
            assertThat(page(person.tester(), token))
                    .hasToString("{community={name=Hoops}, team=null, viewerIsIn=false, viewerTeam=null,"
                            + " canBeCaptain=false}");

            assertThat(mutation(
                            person,
                            joiningAsCaptain(token),
                            "... on JoinByLinkResponse { community { viewerMember { role } } team { id } }"))
                    .containsEntry("community", Map.of("viewerMember", Map.of("role", "MEMBER")))
                    .containsEntry("team", null);

            assertThat(onTeam(reds)).containsExactly(captain.id());
            assertThat(onTeam(blues)).isEmpty();
        }

        @Test
        void twoAsCaptainAtOnce_oneIs_andBothAreOnTheTeam() throws Exception {
            String token = leagues.shareInviteLink("teamId", blues);

            assertThat(inQueueOrder(
                            () -> answer(person, joiningAsCaptain(token)),
                            () -> answer(other, joiningAsCaptain(token))))
                    .containsExactly(JOINED, JOINED);

            assertThat(captainsOf(blues)).containsExactly(person.id());
            assertThat(onTeam(blues)).containsExactlyInAnyOrder(person.id(), other.id());
        }

        @Test
        void onePersonTwiceAtOnce_isOnTheTeamOnce() throws Exception {
            String token = sharedBy(captain);

            assertThat(inQueueOrder(() -> answer(person, joining(token)), () -> answer(person, joining(token))))
                    .containsExactly(JOINED, JOINED);

            assertThat(onTeam(reds)).containsExactly(captain.id(), person.id());
        }

        @Test
        void byTwoLinksAtOnce_isOnTheFirstTeamOnly() throws Exception {
            String ofReds = sharedBy(captain);
            String ofBlues = leagues.shareInviteLink("teamId", blues);

            assertThat(inQueueOrder(() -> answer(person, joining(ofReds)), () -> answer(person, joining(ofBlues))))
                    .containsExactly(JOINED, REFUSED);

            assertThat(onTeam(reds)).containsExactly(captain.id(), person.id());
            assertThat(onTeam(blues)).isEmpty();
        }

        @Test
        void afterTheCaptainSteppedDownAtTheSameMoment_isRefused() throws Exception {
            String token = sharedBy(captain);

            assertThat(inQueueOrder(
                            () -> answer(captain, "endLeagueTeamCaptaincy(teamPlayerId: %s)".formatted(captainOnReds)),
                            () -> answer(person, joining(token))))
                    .containsExactly("EndLeagueTeamCaptaincyResponse", REFUSED);

            assertThat(onTeam(reds)).containsExactly(captain.id());
        }
    }

    @Nested
    class ALinkThatDoesNotWork {

        @ParameterizedTest
        @EnumSource
        void isAnsweredLikeAWrongOne(Ended how) {
            leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
            String token = sharedBy(captain);
            switch (how) {
                case REVOKED -> does(captain, revoking(linkOf(reds)));
                case EXPIRED ->
                    jdbcTemplate.update(
                            "update invite_link set expires_at = ?",
                            Timestamp.from(Instant.now().minusSeconds(60)));
                case THE_TEAM_IS_ARCHIVED -> does(admin, "deleteLeagueTeam(teamId: %s)".formatted(reds));
                case THE_SEASON_IS_OVER ->
                    does(admin, "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));
                case THE_LEAGUE_IS_ARCHIVED -> does(admin, "archiveLeague(leagueId: %s)".formatted(leagueId));
                case TAKEN_OFF_THE_TEAM -> {
                    does(person, joining(token));
                    leagues.removePlayerFromTeam(reds, memberIdOf(person));
                }
                case OUT_OF_THE_LEAGUE -> {
                    does(person, joining(token));
                    leagues.removeMember(leagueId, person.id());
                }
            }

            for (String call : List.of(joining(token), joiningAsCaptain(token))) {
                assertThat(mutation(person, call, "... on Error { message }"))
                        .isEqualTo(mutation(person, joining(WRONG_TOKEN), "... on Error { message }"))
                        .containsEntry("__typename", REFUSED);
            }
            assertThat(page(person.tester(), token)).isNull();
            assertThat(onTeam(reds)).doesNotContain(person.id());
        }

        @Test
        void afterSomebodyWasTakenOff_worksAgain_onceTheyWereAddedAndLeftByThemselves() {
            String token = sharedBy(captain);
            leagues.removePlayerFromTeam(reds, memberIdOf(member));
            assertThat(answer(member, joining(token))).isEqualTo(REFUSED);

            String again = leagues.addPlayerToTeam(reds, memberIdOf(member));
            assertThat(answer(member, joining(token))).as("on the team").isEqualTo(JOINED);
            does(member, "removeTeamPlayer(teamPlayerId: %s)".formatted(again));

            assertThat(answer(member, joining(token))).isEqualTo(JOINED);
            assertThat(onTeam(reds)).containsExactly(captain.id(), member.id());
        }

        @Test
        void afterSomebodyLeftTheTeamAndWasRemovedFromTheLeague_worksAgain_onceTheyWereInvitedAgain() {
            String token = sharedBy(captain);
            does(
                    member,
                    "removeTeamPlayer(teamPlayerId: %s)".formatted(leagues.addPlayerToTeam(reds, memberIdOf(member))));
            leagues.removeMember(leagueId, member.id());
            assertThat(answer(member, joining(token))).isEqualTo(REFUSED);

            leagues.addMember(leagueId, member.tester(), member.id());

            assertThat(answer(member, joining(token))).isEqualTo(JOINED);
        }

        @ParameterizedTest
        @EnumSource
        void isTheTeams_whenACaptaincyEnds(CaptaincyEnds how) {
            String token = sharedBy(captain);
            String ofBlues = leagues.shareInviteLink("teamId", blues);
            switch (how) {
                case STEPS_DOWN -> does(captain, "endLeagueTeamCaptaincy(teamPlayerId: %s)".formatted(captainOnReds));
                case LEAVES_THE_TEAM -> does(captain, "removeTeamPlayer(teamPlayerId: %s)".formatted(captainOnReds));
                case IS_MOVED ->
                    does(admin, "moveTeamPlayer(teamPlayerId: %s, teamId: %s)".formatted(captainOnReds, blues));
                case LEAVES_THE_LEAGUE -> does(captain, MemberTestFixtures.leave("leagueId", leagueId));
                case SOMEBODY_ELSE_IS_CAPTAIN -> leagues.makeCaptain(leagues.addPlayerToTeam(reds, memberIdOf(member)));
                case ALL_CAPTAINCIES_END ->
                    playerService.endCaptaincies(jdbcTemplate.queryForObject(
                            "select id from person where user_id = ? and source is null", Long.class, captain.id()));
            }

            assertThat(answer(person, joining(token))).isEqualTo(REFUSED);
            assertThat(linkSeenBy(admin)).isNull();
            assertThat(answer(person, joining(ofBlues))).as("another team's").isEqualTo(JOINED);
        }

        @Test
        void isNotTheTeams_whenAPlayerLeaves() {
            String token = sharedBy(captain);

            leagues.removePlayerFromTeam(reds, memberIdOf(member));

            assertThat(answer(person, joining(token))).isEqualTo(JOINED);
        }
    }

    @Test
    void whatGoesIntoTheAddress_isInNoLogLineNoRefusalNoExceptionAndNoNotification(CapturedOutput output) {
        loggingSystem.setLogLevel(OWN_CODE, LogLevel.TRACE);
        try {
            String token = sharedBy(captain);
            page(graphQlTester, token);
            does(person, joiningAsCaptain(token));
            leagues.removePlayerFromTeam(reds, memberIdOf(person));
            Map<String, Object> refused = mutation(person, joining(token), "... on Error { message }");
            Throwable refusal =
                    catchThrowable(() -> inviteLinkService.join(token, false, TestConstants.principal(person.id())));
            does(captain, "endLeagueTeamCaptaincy(teamPlayerId: %s)".formatted(captainOnReds));
            awaitEventPublicationsDrained();

            assertThat(output.getAll()).as("the log was captured").contains("joined community " + leagueId);
            assertThat(output.getAll().contains(token)).as("in the log").isFalse();
            assertThat(refused.toString().contains(token)).as("in the refusal").isFalse();
            assertThat(refusal).isInstanceOf(ResourceNotFoundException.class);
            assertThat(refusal.toString().contains(token))
                    .as("in the exception")
                    .isFalse();
            for (String stored : List.of(
                    "notification where position(? in token_map::text) > 0",
                    "event_publication where position(? in serialized_event) > 0")) {
                assertThat(jdbcTemplate.queryForObject("select count(*) from " + stored, Integer.class, token) == 0)
                        .as(stored)
                        .isTrue();
            }
        } finally {
            loggingSystem.setLogLevel(OWN_CODE, null);
        }
    }

    private List<String> inQueueOrder(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate =
                GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(leagueId))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private String memberIdOf(Account account) {
        return leagues.memberId(leagueId, account.id());
    }

    private static String sharing(String teamId) {
        return "shareInviteLink(in: { teamId: %s })".formatted(teamId);
    }

    private static String revoking(String linkId) {
        return "revokeInviteLink(linkId: %s)".formatted(linkId);
    }

    private static String joining(String token) {
        return MemberTestFixtures.joinByLink(token);
    }

    private static String joiningAsCaptain(String token) {
        return "joinByLink(token: \"%s\", asCaptain: true)".formatted(token);
    }

    private static String answer(Account caller, String call) {
        return MemberTestFixtures.answer(caller.tester(), call);
    }

    private static void does(Account caller, String call) {
        MemberTestFixtures.does(caller.tester(), call);
    }

    private String sharedBy(Account sharer) {
        return new LeagueTestFixtures(sharer.tester()).shareInviteLink("teamId", reds);
    }

    private static Map<String, Object> page(GraphQlTester viewer, String token) {
        return part(
                viewer.document("""
                        { inviteLink(token: "%s") {
                          community { name } team { name } viewerIsIn viewerTeam { name } canBeCaptain
                        } }
                        """.formatted(token))
                        .execute()
                        .path("")
                        .entity(MAP)
                        .get(),
                "inviteLink");
    }

    private boolean mayInvite(Account viewer) {
        Map<String, Object> team = redsSeenBy(viewer);
        return team != null && Boolean.TRUE.equals(team.get("can"));
    }

    private Object linkSeenBy(Account viewer) {
        Map<String, Object> team = redsSeenBy(viewer);
        return team == null ? null : team.get("inviteLink");
    }

    private Map<String, Object> redsSeenBy(Account viewer) {
        Map<String, Object> league = part(
                viewer.tester()
                        .document("{ league(idOrSlug: %s) { team(id: %s) { can(action: INVITE) inviteLink { id } } } }"
                                .formatted(leagueId, reds))
                        .execute()
                        .path("")
                        .entity(MAP)
                        .get(),
                "league");
        return league == null ? null : part(league, "team");
    }

    private String leagueLink() {
        Map<String, Object> link = part(
                admin.tester()
                        .document("{ league(idOrSlug: %s) { inviteLink { id } } }".formatted(leagueId))
                        .execute()
                        .path("league")
                        .entity(MAP)
                        .get(),
                "inviteLink");
        return link == null ? null : (String) link.get("id");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> part(Map<String, Object> whole, String name) {
        return (Map<String, Object>) whole.get(name);
    }

    private String linkOf(String teamId) {
        return jdbcTemplate.queryForObject(
                "select id from invite_link where team_id = ? and revoked_at is null",
                String.class,
                Long.valueOf(teamId));
    }

    private List<Long> onTeam(String teamId) {
        return usersOn(teamId, "");
    }

    private List<Long> captainsOf(String teamId) {
        return usersOn(teamId, " and p.captain");
    }

    private List<Long> usersOn(String teamId, String which) {
        return jdbcTemplate.queryForList(
                "select q.user_id from league_team_player p join person q on q.id = p.person_id"
                        + " where p.team_id = ? and p.ended_at is null" + which + " order by p.id",
                Long.class,
                Long.valueOf(teamId));
    }
}
