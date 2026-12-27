package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeagueScheduleReadFirstIntegrationTest extends AbstractIntegrationTest {

    private static final String NEW_START = "2030-01-01T18:00:00Z";
    private static final String MISSING_GAME_ID = String.valueOf(Long.MAX_VALUE);
    private static final ParameterizedTypeReference<Map<String, Object>> ERROR_SHAPE =
            new ParameterizedTypeReference<>() {};

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private LeagueTestFixtures fixtures;

    private String unlistedLeagueGameId;
    private String unlistedLeagueTi;
    private String publicGameId;
    private String publicGameTi;
    private String privateGameInPublicLeagueId;
    private String privateGameTi;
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
        unlistedLeagueTi = fixtures.teamInstanceId(unlistedLeagueGameId, "Reds");

        String publicLeagueId = fixtures.createLeague(orgId, "Open", "PUBLIC");
        fixtures.addMember(publicLeagueId, member, memberId);
        publicGameId = seedGame(publicLeagueId, "PUBLIC");
        publicGameTi = fixtures.teamInstanceId(publicGameId, "Reds");
        privateGameInPublicLeagueId = seedGame(publicLeagueId, "PRIVATE");
        privateGameTi = fixtures.teamInstanceId(privateGameInPublicLeagueId, "Reds");

        casualGameId = admin.document("""
                        mutation { createGame(input: { basketball: {
                          requestId: "%s", localStart: "2030-01-01T18:00", timeZone: "UTC", visibility: PRIVATE,
                          metadata: { format: FIVE_ON_FIVE }
                        }}) { ... on CreateGameResponse { game { id } } } }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    @Test
    void reschedule_strangerOnUnlistedLeague_getsGameNotFound() {
        assertThat(reschedule(stranger, unlistedLeagueGameId))
                .containsEntry("__typename", "GameNotFoundError")
                .containsEntry("gameId", unlistedLeagueGameId);
    }

    @Test
    void forfeit_strangerOnUnlistedLeague_getsGameNotFound() {
        assertThat(forfeit(stranger, unlistedLeagueGameId, unlistedLeagueTi))
                .containsEntry("__typename", "GameNotFoundError")
                .containsEntry("gameId", unlistedLeagueGameId);
    }

    @Test
    void forfeit_privateGameInPublicLeague_stranger_getsGameNotFound() {
        assertThat(forfeit(stranger, privateGameInPublicLeagueId, privateGameTi))
                .containsEntry("__typename", "GameNotFoundError")
                .containsEntry("gameId", privateGameInPublicLeagueId);
    }

    @Test
    void reschedule_casualGameId_getsGameNotFound_identicalToNonexistentId() {
        Map<String, Object> casual = reschedule(admin, casualGameId);
        Map<String, Object> missing = reschedule(admin, MISSING_GAME_ID);

        assertThat(casual).containsEntry("__typename", "GameNotFoundError").containsEntry("gameId", casualGameId);
        assertThat(missing).containsEntry("__typename", "GameNotFoundError");
        assertThat(withoutId(casual, casualGameId)).isEqualTo(withoutId(missing, MISSING_GAME_ID));
    }

    @Test
    void forfeit_casualGameId_getsGameNotFound() {
        assertThat(forfeit(admin, casualGameId, publicGameTi))
                .containsEntry("__typename", "GameNotFoundError")
                .containsEntry("gameId", casualGameId);
    }

    @Test
    void forfeit_memberWithoutUpdate_getsInsufficientLeagueRole() {
        assertThat(forfeit(member, publicGameId, publicGameTi))
                .containsEntry("__typename", "InsufficientLeagueRoleError");
    }

    @Test
    void reschedule_memberWithoutUpdate_getsInsufficientLeagueRole() {
        assertThat(reschedule(member, publicGameId)).containsEntry("__typename", "InsufficientLeagueRoleError");
    }

    @Test
    void forfeitAndReschedule_captainOfAPlayingTeam_getsInsufficientLeagueRole() {
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Captains Org"), "Captains", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        Long memberId = getCurrentUserId(member);
        fixtures.addMember(leagueId, member, memberId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, memberId), memberId);
        String gameId =
                fixtures.scheduleGame(leagueId, seasonId, redsId, fixtures.createTeam(seasonId, "Blues"), "PUBLIC");

        assertThat(forfeit(member, gameId, fixtures.teamInstanceId(gameId, "Reds")))
                .containsEntry("__typename", "InsufficientLeagueRoleError");
        assertThat(reschedule(member, gameId)).containsEntry("__typename", "InsufficientLeagueRoleError");
    }

    @Test
    void confirm_casualGameId_getsGameNotFound() {
        Map<String, Object> casual = confirm(admin, casualGameId);

        assertThat(casual).containsEntry("__typename", "GameNotFoundError").containsEntry("gameId", casualGameId);
    }

    @Test
    void admin_forfeitsAndReschedulesLeagueGame() {
        assertThat(reschedule(admin, publicGameId)).containsEntry("__typename", "RescheduleGameResponse");
        assertThat(forfeit(admin, publicGameId, publicGameTi)).containsEntry("__typename", "ForfeitGameResponse");
        assertThat(forfeit(admin, unlistedLeagueGameId, unlistedLeagueTi))
                .containsEntry("__typename", "ForfeitGameResponse");
    }

    private static Map<String, Object> withoutId(Map<String, Object> error, String id) {
        return Map.of(
                "__typename",
                error.get("__typename"),
                "message",
                String.valueOf(error.get("message")).replace(id, "<id>"));
    }

    private Map<String, Object> reschedule(HttpGraphQlTester tester, String gameId) {
        return tester.document("""
                        mutation { rescheduleGame(input: { gameId: "%s", newStartDate: "%s" }) {
                          __typename
                          ... on Error { message }
                          ... on GameNotFoundError { gameId }
                        } }
                        """.formatted(gameId, NEW_START))
                .execute()
                .path("rescheduleGame")
                .entity(ERROR_SHAPE)
                .get();
    }

    private Map<String, Object> forfeit(HttpGraphQlTester tester, String gameId, String winnerTeamInstanceId) {
        return tester.document("""
                        mutation { forfeitGame(input: { gameId: "%s", winnerTeamInstanceId: "%s" }) {
                          __typename
                          ... on Error { message }
                          ... on GameNotFoundError { gameId }
                        } }
                        """.formatted(gameId, winnerTeamInstanceId))
                .execute()
                .path("forfeitGame")
                .entity(ERROR_SHAPE)
                .get();
    }

    private Map<String, Object> confirm(HttpGraphQlTester tester, String gameId) {
        return tester.document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) {
                          __typename
                          ... on Error { message }
                          ... on GameNotFoundError { gameId }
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
        return fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, visibility);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
