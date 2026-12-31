package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TeamNoticesIntegrationTest extends AbstractFollowIntegrationTest {

    private final Map<String, String> labels = new HashMap<>();

    private Account admin;
    private Account secondAdmin;
    private Account captain;
    private Account otherCaptain;
    private Account member;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String reds;
    private String blues;
    private String whites;
    private String captainOnReds;

    @BeforeEach
    void twoTeamsWithACaptain_andOneWithout() {
        admin = labelled("admin");
        secondAdmin = labelled("second");
        captain = labelled("captain");
        otherCaptain = labelled("other");
        member = labelled("member");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(null, "Hoops", "UNLISTED");
        seasonId = leagues.createSeason(leagueId);
        reds = leagues.createTeam(seasonId, "Reds");
        blues = leagues.createTeam(seasonId, "Blues");
        whites = leagues.createTeam(seasonId, "Whites");
        for (Account account : List.of(secondAdmin, captain, otherCaptain, member)) {
            leagues.addMember(leagueId, account.tester(), account.id());
        }
        leagues.changeRole(leagueId, secondAdmin.id(), "ADMIN");
        captainOnReds = leagues.addPlayerToTeam(reds, memberIdOf(captain));
        leagues.makeCaptain(captainOnReds);
        leagues.makeCaptain(leagues.addPlayerToTeam(blues, memberIdOf(otherCaptain)));
        forgetWhatWasTold();
    }

    @Test
    void whoIsPutOnATeamByAnother_isTold_andSoIsItsCaptain() {
        leagues.addPlayerToTeam(reds, memberIdOf(member));

        assertThat(toldTo(member)).containsExactly("Joined Reds member by admin");
        assertThat(toldTo(captain)).containsExactly("Joined Reds member by admin");
        assertNobodyElseIsTold(admin, secondAdmin, otherCaptain);

        forgetWhatWasTold();
        leagues.addPlayerToTeam(reds, memberIdOf(member));
        assertNobodyElseIsTold(member, captain, admin);
    }

    @Test
    void whatTheCaptainDoes_onlyThePersonHears() {
        does(captain, addCall(reds, "memberId: %s".formatted(memberIdOf(member))));

        assertThat(toldTo(member)).containsExactly("Joined Reds member by captain");
        assertNobodyElseIsTold(captain, admin, secondAdmin);
    }

    @Test
    void ofATeamWithoutACaptain_theOtherOrganizersHear() {
        String player = leagues.addPlayerToTeam(whites, memberIdOf(member));
        leagues.removeTeamPlayer(player);

        assertThat(toldTo(secondAdmin))
                .containsExactlyInAnyOrder("Joined Whites member by admin", "Left Whites member by admin");
        assertNobodyElseIsTold(admin, captain, otherCaptain);
    }

    @Test
    void ofATypedName_onlyTheCaptainHears() {
        does(admin, addCall(reds, "name: \"Sam\""));

        assertThat(toldTo(captain)).containsExactly("Joined Reds Sam by admin");
        assertNobodyElseIsTold(admin, secondAdmin, member);
    }

    @Test
    void whoIsTakenOff_isTold_andWhoLeavesIsNot() {
        leagues.removePlayerFromTeam(reds, memberIdOf(member));
        assertThat(toldTo(member)).contains("Left Reds member by admin");
        assertThat(toldTo(captain)).contains("Left Reds member by admin");

        String again = leagues.addPlayerToTeam(reds, memberIdOf(member));
        forgetWhatWasTold();
        does(member, removeCall(again));

        assertThat(toldTo(captain)).containsExactly("Left Reds member by member");
        assertNobodyElseIsTold(member, admin, secondAdmin);
    }

    @Test
    void whenTheCaptainLeaves_theOrganizersHear() {
        does(captain, removeCall(captainOnReds));

        for (Account organizer : List.of(admin, secondAdmin)) {
            assertThat(toldTo(organizer)).containsExactly("Left Reds captain by captain");
        }
        assertNobodyElseIsTold(captain, otherCaptain);
    }

    @Test
    void whoIsMoved_hearsOfBothTeams_andEachCaptainOfTheirOwn() {
        String player = leagues.addPlayerToTeam(reds, memberIdOf(member));
        forgetWhatWasTold();

        does(admin, "moveTeamPlayer(teamPlayerId: %s, teamId: %s)".formatted(player, blues));

        assertThat(toldTo(member))
                .containsExactlyInAnyOrder("Left Reds member by admin", "Joined Blues member by admin");
        assertThat(toldTo(captain)).containsExactly("Left Reds member by admin");
        assertThat(toldTo(otherCaptain)).containsExactly("Joined Blues member by admin");
        assertNobodyElseIsTold(admin, secondAdmin);
    }

    @Test
    void ofWhoComesInByTheTeamsLink_theCaptainHears_andTheOrganizersWhoIsTheFirstCaptain() {
        String ofReds = leagues.shareInviteLink("teamId", reds);
        String ofWhites = leagues.shareInviteLink("teamId", whites);
        Account first = labelled("first");
        Account second = labelled("another");

        does(first, MemberTestFixtures.joinByLink(ofReds));
        does(first, MemberTestFixtures.joinByLink(ofReds));
        assertThat(toldTo(captain)).containsExactly("Joined Reds first by first");
        assertNobodyElseIsTold(first, admin, secondAdmin);

        does(second, "joinByLink(token: \"%s\", asCaptain: true)".formatted(ofWhites));
        for (Account organizer : List.of(admin, secondAdmin)) {
            assertThat(toldTo(organizer)).containsExactly("Joined Whites another (captain) by another");
        }
        assertNobodyElseIsTold(second);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from notification where template = 'MEMBER_JOINED'", Integer.class))
                .as("told once, not also as a new member")
                .isZero();
    }

    @Test
    void aPlayerWhoBecomesTheFirstCaptainByTheLink_isMadeKnownToTheOrganizers() {
        leagues.addPlayerToTeam(whites, memberIdOf(member));
        String token = leagues.shareInviteLink("teamId", whites);
        forgetWhatWasTold();

        does(member, "joinByLink(token: \"%s\", asCaptain: true)".formatted(token));

        assertThat(toldTo(secondAdmin)).containsExactly("Joined Whites member (captain) by member");
        assertNobodyElseIsTold(member);
    }

    @Test
    void whoIsCopiedIntoANewSeason_isToldOnce_howeverManyTeamsTheyAreOn() {
        leagues.addPlayerToTeam(reds, memberIdOf(member));
        leagues.addPlayerToTeam(blues, memberIdOf(member));
        leagues.addPlayerToTeam(reds, leagues.addTypedName(leagueId, "Sam"));
        leagues.addPlayerToTeam(whites, memberIdOf(admin));
        forgetWhatWasTold();
        String copy = "copyTeams(fromSeasonId: %s, toSeasonId: %s)".formatted(seasonId, leagues.createSeason(leagueId));

        does(admin, copy);
        does(admin, copy);

        assertThat(toldTo(member)).containsExactly("Joined Reds member by admin");
        assertThat(toldTo(captain)).containsExactly("Joined Reds captain (captain) by admin");
        assertThat(toldTo(otherCaptain)).containsExactly("Joined Blues other (captain) by admin");
        assertNobodyElseIsTold(admin, secondAdmin);
    }

    @Test
    void whoIsRemovedFromTheLeague_hearsThatOnly_andTheCaptainOfTheirTeamNowHearsOfIt() {
        String lastSeason = leagues.createSeason(leagueId, "Spring");
        String greens = leagues.createTeam(lastSeason, "Greens");
        leagues.makeCaptain(leagues.addPlayerToTeam(greens, memberIdOf(otherCaptain)));
        leagues.addPlayerToTeam(greens, memberIdOf(member));
        does(admin, "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(lastSeason));
        leagues.addPlayerToTeam(reds, memberIdOf(member));
        forgetWhatWasTold();

        leagues.removeMember(leagueId, member.id());

        assertThat(toldTo(captain))
                .hasSize(1)
                .first()
                .asString()
                .startsWith("Left Reds")
                .endsWith("by admin");
        assertNobodyElseIsTold(member, otherCaptain, admin, secondAdmin);
        assertThat(jdbcTemplate.queryForList(
                        "select user_id from notification where template = 'MEMBER_REMOVED'", Long.class))
                .containsExactly(member.id());
    }

    @Test
    void whoMayNoLongerSeeTheTeam_isShownNeitherItNorItsPlayer() {
        leagues.addPlayerToTeam(reds, memberIdOf(member));
        does(member, MemberTestFixtures.leave("leagueId", leagueId));

        assertThat(notices(member)).singleElement().satisfies(notice -> {
            assertThat(notice.get("team")).isNull();
            assertThat(notice.get("player")).isNull();
        });
    }

    @Test
    void somebodyInABlock_isToldOfWithoutNameAndAccount() {
        Account joiner = labelled("joiner");
        does(joiner, MemberTestFixtures.joinByLink(leagues.shareInviteLink("teamId", reds)));
        does(joiner, removeCall(placeOf(joiner)));
        block(joiner, captain);

        assertThat(notices(captain)).hasSize(2).allSatisfy(notice -> {
            assertThat(notice.get("by")).hasToString("{name=null, user=null}");
            assertThat(notice.get("player")).extracting("person").hasToString("{name=null, user=null}");
        });
    }

    private Account labelled(String label) {
        Account account = account("team-notice-" + label);
        labels.put(account.id().toString(), label);
        return account;
    }

    private String memberIdOf(Account account) {
        return leagues.memberId(leagueId, account.id());
    }

    private String placeOf(Account account) {
        return jdbcTemplate.queryForObject("""
                select player.id from league_team_player player join person on person.id = player.person_id
                where person.user_id = ? and player.ended_at is null""", String.class, account.id());
    }

    private static String addCall(String teamId, String player) {
        return LeagueTestFixtures.addTeamPlayerCall(teamId, player, UUID.randomUUID());
    }

    private static String removeCall(String teamPlayerId) {
        return "removeTeamPlayer(teamPlayerId: %s)".formatted(teamPlayerId);
    }

    private static void does(Account caller, String call) {
        MemberTestFixtures.does(caller.tester(), call);
    }

    private void forgetWhatWasTold() {
        awaitEventPublicationsDrained();
        jdbcTemplate.update("delete from notification");
    }

    private void assertNobodyElseIsTold(Account... accounts) {
        for (Account account : accounts) {
            assertThat(toldTo(account)).as(labels.get(account.id().toString())).isEmpty();
        }
    }

    private List<String> toldTo(Account viewer) {
        return notices(viewer).stream().map(this::inWords).toList();
    }

    private String inWords(Map<String, Object> notice) {
        Map<?, ?> player = (Map<?, ?>) notice.get("player");
        return "%s %s %s%s by %s"
                .formatted(
                        notice.get("__typename").equals("TeamPlayerJoinedNotification") ? "Joined" : "Left",
                        ((Map<?, ?>) notice.get("team")).get("name"),
                        labelOf(player.get("person")),
                        Boolean.TRUE.equals(player.get("captain")) ? " (captain)" : "",
                        labelOf(notice.get("by")));
    }

    private Object labelOf(Object shown) {
        Map<?, ?> person = (Map<?, ?>) shown;
        Map<?, ?> account = (Map<?, ?>) person.get("user");
        return account == null ? person.get("name") : labels.get(account.get("id"));
    }

    private List<Map<String, Object>> notices(Account viewer) {
        awaitEventPublicationsDrained();
        return viewer
                .tester()
                .document("""
                        { notifications(first: 50) { edges { node {
                          __typename
                          ... on TeamPlayerJoinedNotification {
                            team { name } player { captain person { name user { id } } } by { name user { id } }
                          }
                          ... on TeamPlayerLeftNotification {
                            team { name } player { captain person { name user { id } } } by { name user { id } }
                          }
                        } } } }
                        """)
                .execute()
                .path("notifications.edges[*].node")
                .entityList(MAP)
                .get()
                .stream()
                .filter(notice -> notice.containsKey("by"))
                .toList();
    }
}
