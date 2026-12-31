package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.assertAssistsSaved;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class ConfirmFinalizesIntegrationTest extends AbstractIntegrationTest {

    private static final String BASKETBALL = "basketball: { format: FIVE_ON_FIVE, periods: 4 }";

    private HttpGraphQlTester owner;
    private HttpGraphQlTester participant;
    private Long participantId;
    private LeagueTestFixtures fixtures;
    private String gameId;
    private String homeSideId;
    private String awaySideId;

    @BeforeEach
    void setUpUsers() {
        owner = provisionedTester("cf-owner");
        participant = provisionedTester("cf-participant");
        participantId = getCurrentUserId(participant);
        fixtures = new LeagueTestFixtures(owner);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                BASKETBALL,
                "baseball: { innings: 9 }",
                "football: { format: FLAG_FOOTBALL, periods: 4 }",
                "tennis: { format: DOUBLES, bestOf: 3 }",
                "pickleball: { format: DOUBLES, bestOf: 3 }",
                "volleyball: { format: INDOOR, bestOf: 3 }",
                "soccer: { format: ELEVEN_ON_ELEVEN, periods: 2 }"
            })
    void aSentScore_countsOnceItIsConfirmed_inEverySport(String sport) {
        aGameOf(sport);
        fixtures.reportWithScore(participant, gameId, homeSideId, 2, awaySideId, 1);

        confirm("gameStatus result { state isStated } winnerSide { id }")
                .path("confirmGameResult.game")
                .matchesJsonStrictly("""
                        {
                          "gameStatus": "FINALIZED",
                          "result": { "state": "FINAL", "isStated": false },
                          "winnerSide": { "id": "%s" }
                        }
                        """.formatted(homeSideId));
    }

    @Test
    void confirm_answersWithTheSides_andTheOneThatWon() {
        aGameOf(BASKETBALL);
        fixtures.reportWithScore(participant, gameId, homeSideId, 2, awaySideId, 1);

        confirm("""
                participationType
                sides { id }
                winnerSide {
                  id name can(action: JOIN)
                  score { ... on PointsScore { points } }
                  athletes { person { user { id } } }
                }
                """).path("confirmGameResult.game").matchesJsonStrictly("""
                        {
                          "participationType": "TEAM",
                          "sides": [{ "id": "%1$s" }, { "id": "%2$s" }],
                          "winnerSide": {
                            "id": "%1$s", "name": "Reds", "can": false,
                            "score": { "points": 2 },
                            "athletes": [{ "person": { "user": { "id": "%3$d" } } }]
                          }
                        }
                        """.formatted(
                        homeSideId, awaySideId, participantId));
    }

    @Test
    void onceConfirmed_aPlayerEntersNoNumbersAnymore_andAnAdminDoes() {
        aGameOf(BASKETBALL);
        MemberTestFixtures.does(owner, "startGame(input: { id: %s })".formatted(gameId));
        Long place = rosters.placeOf(gameId, participantId);
        assertAssistsSaved(saveAssists(participant, place, gameId, 3), 3);
        fixtures.reportWithScore(participant, gameId, homeSideId, 2, awaySideId, 1);
        assertAssistsSaved(saveAssists(participant, place, gameId, 4), 4);

        confirm("id");

        assertRefusedError(saveAssists(participant, place, gameId, 5));
        assertAssistsSaved(saveAssists(owner, place, gameId, 6), 6);
    }

    private void aGameOf(String sport) {
        String leagueId =
                fixtures.createLeague(fixtures.createOrganization("Confirm Org"), "Confirm League", "PUBLIC", sport);
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(leagueId, participant, participantId);
        fixtures.addPlayerToTeam(redsId, fixtures.memberId(leagueId, participantId));
        gameId = fixtures.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        homeSideId = fixtures.sideId(gameId, "Reds");
        awaySideId = fixtures.sideId(gameId, "Blues");
    }

    private GraphQlTester.Response confirm(String selection) {
        String confirm = LeagueTestFixtures.confirm(gameId, homeSideId, 2, awaySideId, 1);
        GraphQlTester.Response response = owner.document(
                        "mutation { %s { __typename ... on ConfirmGameResultResponse { game { %s } } } }"
                                .formatted(confirm, selection))
                .execute();
        assertThat(response.path("confirmGameResult.__typename")
                        .entity(String.class)
                        .get())
                .isEqualTo("ConfirmGameResultResponse");
        return response;
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
