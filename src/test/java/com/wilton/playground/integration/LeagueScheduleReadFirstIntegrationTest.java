package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeagueScheduleReadFirstIntegrationTest extends AbstractIntegrationTest {

    private static final String NEW_START = "2030-01-01T18:00";
    private static final String MISSING_GAME_ID = String.valueOf(Long.MAX_VALUE);
    private static final ParameterizedTypeReference<Map<String, Object>> ERROR_SHAPE =
            new ParameterizedTypeReference<>() {};

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private LeagueTestFixtures fixtures;

    private String unlistedLeagueGameId;
    private String unlistedLeagueSideId;
    private String publicGameId;
    private String publicGameSideId;
    private String privateGameInPublicLeagueId;
    private String privateGameSideId;
    private String casualGameId;

    @BeforeEach
    void setUp() {
        admin = provisionedTester("rf-admin");
        member = provisionedTester("rf-member");
        stranger = provisionedTester("rf-stranger");
        Long memberId = getCurrentUserId(member);
        fixtures = new LeagueTestFixtures(admin);
        String orgId = fixtures.createOrganization("Read First Org");

        String unlistedLeagueId = fixtures.createLeague(orgId, "Hidden", "UNLISTED");
        unlistedLeagueGameId = seedGame(unlistedLeagueId, "PUBLIC");
        unlistedLeagueSideId = fixtures.sideId(unlistedLeagueGameId, "Reds");

        String publicLeagueId = fixtures.createLeague(orgId, "Open", "PUBLIC");
        fixtures.addMember(publicLeagueId, member, memberId);
        publicGameId = seedGame(publicLeagueId, "PUBLIC");
        publicGameSideId = fixtures.sideId(publicGameId, "Reds");
        privateGameInPublicLeagueId = seedGame(publicLeagueId, "PRIVATE");
        privateGameSideId = fixtures.sideId(privateGameInPublicLeagueId, "Reds");

        casualGameId = admin.document("""
                        mutation { createGame(input: {
                          requestId: "%s", localStart: "2030-01-01T18:00", timeZone: "UTC", visibility: PRIVATE,
                          sport: { basketball: { format: FIVE_ON_FIVE } }
                        }) { ... on CreateGameResponse { game { id } } } }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    @Test
    void move_strangerOnUnlistedLeague_isRefusedAsForAMissingGame() {
        assertThat(move(stranger, unlistedLeagueGameId))
                .containsEntry("__typename", "RefusedError")
                .isEqualTo(move(stranger, MISSING_GAME_ID));
    }

    @Test
    void forfeit_ofAGameTheStrangerMayNotSee_isRefusedAsForAMissingGame() {
        Map<String, Object> missing = forfeit(stranger, MISSING_GAME_ID, publicGameSideId);

        assertThat(missing).containsEntry("__typename", "RefusedError");
        assertThat(forfeit(stranger, unlistedLeagueGameId, unlistedLeagueSideId))
                .isEqualTo(missing);
        assertThat(forfeit(stranger, privateGameInPublicLeagueId, privateGameSideId))
                .isEqualTo(missing);
    }

    @Test
    void forfeit_ofAGameInNoLeague_isRefused() {
        assertThat(forfeit(admin, casualGameId, publicGameSideId)).containsEntry("__typename", "RefusedError");
    }

    @Test
    void forfeit_memberWithoutUpdate_isRefused() {
        assertThat(forfeit(member, publicGameId, publicGameSideId)).containsEntry("__typename", "RefusedError");
    }

    @Test
    void move_memberWithoutUpdate_isRefused() {
        assertThat(move(member, publicGameId)).containsEntry("__typename", "RefusedError");
    }

    @Test
    void refreshSide_strangerOnAPublicGameOfAnUnlistedLeague_isRefusedAsForAMissingSide() {
        assertThat(refreshSide(stranger, unlistedLeagueSideId))
                .containsEntry("__typename", "RefusedError")
                .isEqualTo(refreshSide(stranger, MISSING_GAME_ID));
    }

    @Test
    void refreshSide_strangerOnAPublicGame_getsInsufficientLeagueRole() {
        assertThat(refreshSide(stranger, publicGameSideId)).containsEntry("__typename", "InsufficientLeagueRoleError");
    }

    @Test
    void forfeitAndMove_captainOfAPlayingTeam_isRefused() {
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Captains Org"), "Captains", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        Long memberId = getCurrentUserId(member);
        fixtures.addMember(leagueId, member, memberId);
        fixtures.rosterAndCaptain(redsId, fixtures.memberId(leagueId, memberId), memberId);
        String gameId = fixtures.scheduleGame(seasonId, redsId, fixtures.createTeam(seasonId, "Blues"), "PUBLIC");

        assertThat(forfeit(member, gameId, fixtures.sideId(gameId, "Reds")))
                .containsEntry("__typename", "RefusedError");
        assertThat(move(member, gameId)).containsEntry("__typename", "RefusedError");
    }

    @Test
    void confirm_ofAGameInNoLeague_isRefused() {
        assertThat(confirm(admin, casualGameId)).containsEntry("__typename", "RefusedError");
    }

    @Test
    void admin_forfeitsAndMovesLeagueGame() {
        assertThat(move(admin, publicGameId)).containsEntry("__typename", "UpdateGameResponse");
        assertThat(forfeit(admin, publicGameId, publicGameSideId)).containsEntry("__typename", "ForfeitGameResponse");
        assertThat(forfeit(admin, unlistedLeagueGameId, unlistedLeagueSideId))
                .containsEntry("__typename", "ForfeitGameResponse");
    }

    private Map<String, Object> move(HttpGraphQlTester tester, String gameId) {
        return tester.document("""
                        mutation { updateGame(input: { id: "%s", localStart: "%s" }) {
                          __typename
                          ... on Error { message }
                        } }
                        """.formatted(gameId, NEW_START))
                .execute()
                .path("updateGame")
                .entity(ERROR_SHAPE)
                .get();
    }

    private Map<String, Object> refreshSide(HttpGraphQlTester tester, String sideId) {
        return tester.document("mutation { %s { __typename ... on Error { message } } }"
                        .formatted(RosterMutations.refreshSide(sideId)))
                .execute()
                .path("refreshSideFromTeam")
                .entity(ERROR_SHAPE)
                .get();
    }

    private Map<String, Object> forfeit(HttpGraphQlTester tester, String gameId, String winnerSideId) {
        return tester.document("""
                        mutation { forfeitGame(input: { gameId: "%s", winnerSideId: "%s" }) {
                          __typename
                          ... on Error { message }
                        } }
                        """.formatted(gameId, winnerSideId))
                .execute()
                .path("forfeitGame")
                .entity(ERROR_SHAPE)
                .get();
    }

    private Map<String, Object> confirm(HttpGraphQlTester tester, String gameId) {
        return tester.document("""
                        mutation { confirmGameResult(input: { gameId: "%s", totals: [] }) {
                          __typename
                          ... on Error { message }
                        } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult")
                .entity(ERROR_SHAPE)
                .get();
    }

    private String seedGame(String leagueId, String visibility) {
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        return fixtures.scheduleGame(seasonId, redsId, bluesId, visibility);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
