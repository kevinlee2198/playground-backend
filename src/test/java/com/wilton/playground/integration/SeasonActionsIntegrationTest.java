package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.graphql.test.tester.GraphQlTester;

class SeasonActionsIntegrationTest extends AbstractFollowIntegrationTest {

    private Account admin;
    private LeagueTestFixtures leagues;
    private String organizationId;
    private String leagueId;
    private String seasonId;
    private String lastSeasonId;
    private String divisionId;

    enum Person {
        ADMIN,
        ADMIN_OF_THE_ORGANIZATION,
        CAPTAIN,
        MEMBER,
        STRANGER
    }

    enum State {
        RUNNING,
        OVER,
        IN_AN_ARCHIVED_LEAGUE
    }

    @BeforeEach
    void aSeasonWithADivision() {
        admin = account("season-actions-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        organizationId = leagues.createOrganization("Metro");
        leagueId = leagues.createLeague(organizationId, "Hoops", "PUBLIC");
        lastSeasonId = leagues.createSeason(leagueId, "Spring");
        seasonId = leagues.createSeason(leagueId, "Autumn");
        divisionId = leagues.createDivision(seasonId, "Monday");
    }

    @ParameterizedTest
    @CsvSource({"ADMIN, true", "ADMIN_OF_THE_ORGANIZATION, true", "CAPTAIN, false", "MEMBER, false", "STRANGER, false"})
    void onlyAnOrganizerChangesASeasonAndAddsToIt_andThePageIsToldTheSame(Person person, boolean allowed) {
        Account viewer = viewerWhoIs(person);

        assertThat(can("UPDATE", viewer.tester())).isEqualTo(allowed);
        assertThat(can("ADD_TEAMS", viewer.tester())).isEqualTo(allowed);
        assertThat(can("ADD_DIVISIONS", viewer.tester())).isEqualTo(allowed);
        assertThat(changes(viewer)).allMatch(answer -> answer.equals(REFUSED) != allowed);
        assertThat(additions(viewer)).allMatch(answer -> answer.equals(REFUSED) != allowed);
    }

    @ParameterizedTest
    @CsvSource({"RUNNING, true, true", "OVER, true, false", "IN_AN_ARCHIVED_LEAGUE, false, false"})
    void aSeasonThatIsOver_isStillChangedButGetsNoTeamsAndDivisions_andAnArchivedLeagueKeepsBoth(
            State state, boolean changed, boolean getsMore) {
        switch (state) {
            case RUNNING -> {}
            case OVER ->
                MemberTestFixtures.does(
                        admin.tester(),
                        "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));
            case IN_AN_ARCHIVED_LEAGUE ->
                MemberTestFixtures.does(admin.tester(), "archiveLeague(leagueId: %s)".formatted(leagueId));
        }

        assertThat(can("UPDATE", admin.tester())).isEqualTo(changed);
        assertThat(can("ADD_TEAMS", admin.tester())).isEqualTo(getsMore);
        assertThat(can("ADD_DIVISIONS", admin.tester())).isEqualTo(getsMore);
        assertThat(changes(admin)).allMatch(answer -> answer.equals(REFUSED) != changed);
        assertThat(additions(admin)).allMatch(answer -> answer.equals(REFUSED) != getsMore);
    }

    @Test
    void aVisitor_isToldNo() {
        assertThat(can("UPDATE", graphQlTester)).isFalse();
        assertThat(can("ADD_TEAMS", graphQlTester)).isFalse();
        assertThat(can("ADD_DIVISIONS", graphQlTester)).isFalse();
    }

    private List<String> changes(Account caller) {
        return List.of(
                answer(caller, "updateSeason(input: { seasonId: %s, name: \"Winter\" })".formatted(seasonId)),
                answer(caller, "renameDivision(input: { divisionId: %s, name: \"Wednesday\" })".formatted(divisionId)));
    }

    private List<String> additions(Account caller) {
        return List.of(
                answer(
                        caller,
                        "createDivision(input: { requestId: \"%s\", seasonId: %s, name: \"Tuesday\" })"
                                .formatted(UUID.randomUUID(), seasonId)),
                answer(caller, LeagueTestFixtures.createTeamCall(seasonId, "Blues", UUID.randomUUID())),
                answer(caller, "copyTeams(fromSeasonId: %s, toSeasonId: %s)".formatted(lastSeasonId, seasonId)));
    }

    private static String answer(Account caller, String call) {
        return MemberTestFixtures.answer(caller.tester(), call);
    }

    private boolean can(String action, GraphQlTester viewer) {
        return viewer.document("{ league(idOrSlug: %s) { season(id: %s) { can(action: %s) } } }"
                        .formatted(leagueId, seasonId, action))
                .execute()
                .path("league.season.can")
                .entity(Boolean.class)
                .get();
    }

    private Account viewerWhoIs(Person person) {
        if (person == Person.ADMIN) {
            return admin;
        }
        Account viewer = account("season-actions-viewer");
        switch (person) {
            case ADMIN_OF_THE_ORGANIZATION -> leagues.addOrgAdmin(organizationId, viewer.tester(), viewer.id());
            case CAPTAIN -> {
                leagues.addMember(leagueId, viewer.tester(), viewer.id());
                leagues.rosterAndCaptain(
                        leagues.createTeam(seasonId, "Reds"), leagues.memberId(leagueId, viewer.id()), viewer.id());
            }
            case MEMBER -> leagues.addMember(leagueId, viewer.tester(), viewer.id());
            default -> {}
        }
        return viewer;
    }
}
