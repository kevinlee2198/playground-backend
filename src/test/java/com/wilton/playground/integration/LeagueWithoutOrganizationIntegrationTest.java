package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LeagueWithoutOrganizationIntegrationTest extends AbstractFollowIntegrationTest {

    private Account founder;
    private Account member;
    private Account stranger;
    private LeagueTestFixtures leagues;

    @BeforeEach
    void people() {
        founder = account("alone-founder");
        member = account("alone-member");
        stranger = account("alone-stranger");
        leagues = new LeagueTestFixtures(founder.tester());
    }

    @Test
    void anybodySignedIn_canFoundOne_andRunItToItsEnd() {
        String league = leagues.createLeague(null, "Sunday Runners", "PUBLIC");

        assertThat(read(stranger, league))
                .containsEntry("name", "Sunday Runners")
                .containsEntry("organization", null);
        assertThat(typename(founder, "updateLeague(input: { leagueId: %s, name: \"Monday Runners\" })", league))
                .isEqualTo("UpdateLeagueResponse");
        assertThat(typename(stranger, "updateLeague(input: { leagueId: %s, name: \"Mine\" })", league))
                .isEqualTo(REFUSED);
        assertThat(read(founder, league)).containsEntry("name", "Monday Runners");

        String season = leagues.createSeason(league);
        String reds = leagues.createTeam(season, "Reds");
        String blues = leagues.createTeam(season, "Blues");
        leagues.addMember(league, member.tester(), member.id());
        leagues.rosterAndCaptain(reds, leagues.leaguePlayerId(league, member.id()), member.id());
        String game = leagues.scheduleGame(league, season, reds, blues, "PUBLIC");
        leagues.reportWithScore(
                member.tester(),
                game,
                leagues.teamInstanceId(game, "Reds"),
                3,
                leagues.teamInstanceId(game, "Blues"),
                1);
        assertThat(viewerLeagueRole(member, game)).isEqualTo("CAPTAIN");
        assertThat(viewerLeagueRole(founder, game)).isEqualTo("ADMIN");

        assertThat(typename(member, "leaveLeague(leagueId: %s)", league)).isEqualTo("LeaveLeagueResponse");
        assertThat(typename(founder, "archiveLeague(leagueId: %s)", league)).isEqualTo("ArchiveLeagueResponse");
        assertThat(typename(founder, "updateLeague(input: { leagueId: %s, name: \"Again\" })", league))
                .isEqualTo(REFUSED);
    }

    @Test
    void anUnlistedOne_isHiddenFromEverybodyElse_alsoFromAnAdminOfSomeOrganization() {
        new LeagueTestFixtures(stranger.tester()).createOrganization("Metro");
        String league = leagues.createLeague(null, "Quiet Runners", "UNLISTED");
        leagues.addMember(league, member.tester(), member.id());

        assertThat(read(stranger, league)).isNull();
        assertThat(read(member, league)).containsEntry("name", "Quiet Runners");
    }

    @Test
    void createdAgain_isTheSameOne_butNotForSomebodyWhoMayNoLongerSeeIt() {
        String create = """
                createLeague(input: {
                  requestId: "%s", name: "Quiet Runners", timezone: "America/New_York", visibility: UNLISTED,
                  gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                })""".formatted(UUID.randomUUID());
        String league = created(create);
        assertThat(created(create)).isEqualTo(league);

        leagues.addMember(league, member.tester(), member.id());
        leagues.promoteToAdmin(league, member.id());
        assertThat(typename(founder, "leaveLeague(leagueId: %s)", league)).isEqualTo("LeaveLeagueResponse");

        assertThat(mutation(founder, create, "").get("__typename")).isEqualTo(REFUSED);
    }

    @Test
    void theSameRequest_withAnOrganizationTheSecondTime_isRefused() {
        String create = """
                createLeague(input: {
                  requestId: "%s", organizationId: %s, name: "Runners", timezone: "America/New_York",
                  gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                })""";
        UUID requestId = UUID.randomUUID();
        created(create.formatted(requestId, null));

        assertThat(mutation(founder, create.formatted(requestId, leagues.createOrganization("Metro")), "")
                        .get("__typename"))
                .isEqualTo(REFUSED);
    }

    @Test
    void theIdOfAGroup_isNotALeague() {
        String group = new GroupTestFixtures(founder.tester()).createGroup("Pickup");

        assertThat(read(founder, group)).isNull();
        assertThat(typename(founder, "updateLeague(input: { leagueId: %s, name: \"Mine\" })", group))
                .isEqualTo(REFUSED);
    }

    private String created(String call) {
        Map<String, Object> answer = mutation(founder, call, "... on CreateLeagueResponse { league { id } }");
        assertThat(answer).containsEntry("__typename", "CreateLeagueResponse");
        return (String) ((Map<?, ?>) answer.get("league")).get("id");
    }

    private static Map<String, Object> read(Account viewer, String league) {
        Map<String, Object> data = viewer.tester()
                .document("query { league(idOrSlug: \"%s\") { name organization { id } } }".formatted(league))
                .execute()
                .path("")
                .entity(MAP)
                .get();
        @SuppressWarnings("unchecked")
        Map<String, Object> found = (Map<String, Object>) data.get("league");
        return found;
    }

    private static String viewerLeagueRole(Account viewer, String game) {
        return viewer.tester()
                .document("query { game(id: \"%s\") { viewerLeagueRole } }".formatted(game))
                .execute()
                .path("game.viewerLeagueRole")
                .entity(String.class)
                .get();
    }

    private static Object typename(Account caller, String call, String id) {
        return mutation(caller, call.formatted(id), "").get("__typename");
    }
}
