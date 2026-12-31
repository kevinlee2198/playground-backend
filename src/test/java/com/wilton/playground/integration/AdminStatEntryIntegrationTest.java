package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.assertAssistsSaved;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class AdminStatEntryIntegrationTest extends AbstractIntegrationTest {

    private HttpGraphQlTester owner;
    private HttpGraphQlTester orgAdmin;
    private HttpGraphQlTester player;
    private HttpGraphQlTester otherPlayer;
    private HttpGraphQlTester plainMember;
    private Long playerId;
    private Long otherPlayerId;
    private LeagueTestFixtures fixtures;
    private String leagueId;
    private String seasonId;
    private String redsId;
    private String bluesId;

    @BeforeEach
    void setUpLeague() {
        owner = provisionedTester("ase-owner");
        orgAdmin = provisionedTester("ase-org-admin");
        player = provisionedTester("ase-player");
        otherPlayer = provisionedTester("ase-other-player");
        plainMember = provisionedTester("ase-plain-member");
        playerId = getCurrentUserId(player);
        otherPlayerId = getCurrentUserId(otherPlayer);

        fixtures = new LeagueTestFixtures(owner);
        String orgId = fixtures.createOrganization("Stat Org");
        leagueId = fixtures.createLeague(orgId, "Stat League", "PUBLIC");
        seasonId = fixtures.createSeason(leagueId);
        redsId = fixtures.createTeam(seasonId, "Reds");
        bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addOrgAdmin(orgId, orgAdmin, getCurrentUserId(orgAdmin));
        fixtures.addMember(leagueId, player, playerId);
        fixtures.addMember(leagueId, otherPlayer, otherPlayerId);
        fixtures.addMember(leagueId, plainMember, getCurrentUserId(plainMember));
        fixtures.rosterAndCaptain(redsId, fixtures.memberId(leagueId, playerId), null);
        fixtures.rosterAndCaptain(bluesId, fixtures.memberId(leagueId, otherPlayerId), null);
    }

    @Test
    void leagueAdmin_createsAndUpdatesPlayerStat_onFinalizedLeagueGame() {
        String gameId = startedLeagueGame();
        Long player = rosters.placeOf(gameId, playerId);
        assertAssistsSaved(saveAssists(owner, player, gameId, 3), 3);
        endAndFinalize(owner, gameId);

        assertAssistsSaved(saveAssists(orgAdmin, player, gameId, 9), 9);
        assertAssistsSaved(saveAssists(orgAdmin, rosters.placeOf(gameId, otherPlayerId), gameId, 4), 4);
    }

    @Test
    void leagueAdmin_selfReportGame_createsStatForOtherPlayer() {
        String gameId = startedLeagueGame();
        owner.document("""
                        mutation { updateGame(input: { id: %s, statEntryMode: SELF_REPORT }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("updateGame.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameResponse");

        Long other = rosters.placeOf(gameId, otherPlayerId);
        assertRefusedError(saveAssists(player, other, gameId, 5));
        assertAssistsSaved(saveAssists(orgAdmin, other, gameId, 5), 5);
    }

    @Test
    void plainLeagueMember_denied() {
        String gameId = startedLeagueGame();

        assertRefusedError(saveAssists(plainMember, rosters.placeOf(gameId, playerId), gameId, 2));
    }

    @Test
    void groupAdmin_createsAndUpdatesPlayerStat_onFinalizedGroupGame() {
        GroupGame group = startedGroupGame();
        endAndFinalize(group.owner(), group.gameId());

        Long place = rosters.placeOf(group.gameId(), group.ownerId());
        assertAssistsSaved(saveAssists(group.groupAdmin(), place, group.gameId(), 6), 6);
        assertAssistsSaved(saveAssists(group.groupAdmin(), place, group.gameId(), 8), 8);
    }

    private record GroupGame(HttpGraphQlTester owner, Long ownerId, HttpGraphQlTester groupAdmin, String gameId) {}

    private String startedLeagueGame() {
        String gameId = fixtures.scheduleGame(seasonId, redsId, bluesId, "PUBLIC");
        startGame(owner, gameId);
        return gameId;
    }

    private GroupGame startedGroupGame() {
        HttpGraphQlTester groupOwner = provisionedTester("ase-group-owner");
        HttpGraphQlTester groupAdmin = provisionedTester("ase-group-admin");
        Long groupOwnerId = getCurrentUserId(groupOwner);
        Long groupAdminId = getCurrentUserId(groupAdmin);
        HttpGraphQlTester creator = provisionedTester("ase-group-creator");

        GroupTestFixtures groups = new GroupTestFixtures(creator);
        String groupId = groups.createGroup("Stat Hoops");
        groups.addMember(groupId, groupOwner, groupOwnerId);
        groups.addMember(groupId, groupAdmin, groupAdminId);
        groups.changeRole(groupId, groupAdminId, "ADMIN");

        String gameId = groups.firstGameOwnedBy(groupOwnerId, groups.createGameSeries(groupId));
        rosters.letTheStartPass(gameId);

        RosterMutations.sideFrom(groupOwner, RosterMutations.addSide(gameId, "Team A", groupOwnerId));
        startGame(groupOwner, gameId);
        return new GroupGame(groupOwner, groupOwnerId, groupAdmin, gameId);
    }

    private void startGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation { startGame(input: { id: %s }) { ... on StartGameResponse { game { id } } } }
                        """.formatted(gameId))
                .execute()
                .path("startGame.game.id")
                .hasValue();
    }

    private void endAndFinalize(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation { endGame(input: { id: %s }) { ... on EndGameResponse { game { id } } } }
                        """.formatted(gameId)).execute().path("endGame.game.id").hasValue();
        tester.document("""
                        mutation {
                          finalizeGameResults(input: { id: %s }) {
                            ... on FinalizeGameResultsResponse { game { gameStatus } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("finalizeGameResults.game.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED");
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
