package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OtherKindOfSideIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final long NO_SIDE = 999_999_999L;

    private Account owner;
    private Account stranger;

    @BeforeEach
    void setUpAccounts() {
        owner = account("other-kind-owner");
        stranger = account("other-kind-stranger");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "addUserToTeamInstance(input: { teamInstanceId: $side, userId: $user })",
                "addGuestToTeamInstance(input: { teamInstanceId: $side, displayName: \"Cy\" })",
                "removeUserFromTeamInstance(input: { teamInstanceId: $side, userId: $owner })",
                "removeUserFromTeamInstance(input: { teamInstanceId: $side, userId: $user })",
                "removeUsersFromTeamInstance(input: { teamInstanceId: $side, userIds: [] })",
                "removeUsersFromTeamInstance(input: { teamInstanceId: $side, userIds: [$owner] })",
                "removeGameParticipant(input: { teamInstance: { id: $side } })"
            })
    void anOperationOnATeam_answersASinglesSideLikeAMissingTeam_andChangesNothing(String call) {
        assertAnsweredLikeAMissingSide(call, plannedSingles(owner, "tennis").first());
    }

    @Test
    void theRemovalOfAHiddenMember_answersASinglesSideLikeAMissingTeam_andChangesNothing() {
        Account player = account("other-kind-player");
        String gameId = startedGame(owner, "tennis", "format: SINGLES", player);
        block(player, owner);
        String handle = owner.tester()
                .document("""
                        query { game(id: %s) { participants(first: 1) { edges { node {
                          ... on IndividualParticipant { participant { ... on HiddenUser { id } } }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[0].node.participant.id")
                .entity(String.class)
                .get();

        assertAnsweredLikeAMissingSide(
                "removeHiddenUserFromTeamInstance(input: { teamInstanceId: $side, hiddenUserId: \"%s\" })"
                        .formatted(handle),
                sidesOf(gameId).first());
    }

    @ParameterizedTest
    @ValueSource(strings = "removeGameParticipant(input: { individual: { id: $side } })")
    void theRemovalOfASinglesSide_answersATeamLikeAMissingSide_andChangesNothing(String call) {
        Long team =
                plannedTeams(owner, "tennis", "{ format: DOUBLES }", "PUBLIC").first();
        rosters.putOnTeam(owner.id(), team);

        assertAnsweredLikeAMissingSide(call, team);
    }

    @Test
    void theRefresh_answersASinglesSideLikeAMissingTeam_andChangesNothing() {
        Long side = plannedSingles(owner, "tennis").first();
        List<Map<String, Object>> before = rosters.savedSidesPlayersAndScores();

        for (Account caller : List.of(owner, stranger)) {
            assertThat(refreshWithoutTheId(caller, side))
                    .contains("TeamInstanceNotFoundError")
                    .isEqualTo(refreshWithoutTheId(caller, NO_SIDE));
        }

        assertThat(rosters.savedSidesPlayersAndScores()).isEqualTo(before);
    }

    private String refreshWithoutTheId(Account caller, Long side) {
        return mutation(
                        caller,
                        on(side, "refreshTeamInstanceFromTeam(input: { teamInstanceId: $side })"),
                        "... on TeamInstanceNotFoundError { message teamInstanceId }")
                .toString()
                .replace(side.toString(), "$side");
    }

    private void assertAnsweredLikeAMissingSide(String call, Long side) {
        List<Map<String, Object>> before = rosters.savedSidesPlayersAndScores();

        for (Account caller : List.of(owner, stranger)) {
            assertThat(refusalWithoutReference(caller, on(side, call)))
                    .containsEntry("__typename", "RefusedError")
                    .isEqualTo(refusalWithoutReference(caller, on(NO_SIDE, call)));
        }

        assertThat(rosters.savedSidesPlayersAndScores()).isEqualTo(before);
    }

    private String on(Long side, String call) {
        return call.replace("$side", side.toString())
                .replace("$owner", owner.id().toString())
                .replace("$user", stranger.id().toString());
    }
}
