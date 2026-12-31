package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ANSWERED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.SIDE_ADDED;
import static com.wilton.playground.integration.RosterMutations.addGuestToTeam;
import static com.wilton.playground.integration.RosterMutations.addSide;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GameWithoutAnOwnerIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private Account admin;
    private Account member;
    private Account stranger;
    private String groupId;
    private List<String> games;
    private String gameId;

    @BeforeEach
    void makeAGroupsGameThatNobodyOwns() {
        admin = account("no-owner-admin");
        member = account("no-owner-member");
        stranger = account("no-owner-stranger");
        GroupTestFixtures groups = new GroupTestFixtures(admin.tester());
        groupId = groups.createGroup("No Owner");
        groups.addMember(groupId, member.tester(), member.id());
        games = groups.comingGames(groups.createGameSeries(groupId));
        gameId = games.getFirst();
    }

    @Test
    void membersReadIt_alsoInLists_andStrangersDoNot() {
        assertThat(opened(member)).containsEntry("members", Map.of("edges", List.of()));
        assertThat(gamesOfTheGroup(member)).containsExactlyElementsOf(games);
        assertThat(gamesListedTo(member))
                .as("the list of what everybody may see")
                .isEmpty();

        assertThat(body(stranger, RosterQueries.ofGame(gameId, "")).get("errors"))
                .isNotNull();
        assertThat(gamesListedTo(stranger)).isEmpty();
    }

    @Test
    void aMemberAnswers_andBringsAGuestToTheirTeam() {
        assertThat(mutationTypename(admin, addSide(gameId, "Home"))).isEqualTo(SIDE_ADDED);
        Long home = rosters.teamNamed("Home", Long.valueOf(gameId));

        assertThat(mutationTypename(member, sayIn(gameId, home))).isEqualTo(ANSWERED);
        assertThat(rosterOf(home.toString())).containsExactly(member.id());
        assertThat(mutationTypename(member, addGuestToTeam(gameId, home, "Dave")))
                .isEqualTo(ATHLETE_ADDED);
        assertRefused(stranger, sayIn(gameId));
    }

    @Test
    void anAdminStartsIt_andAMemberDoesNot() {
        assertRefused(member, "startGame(input: { id: %s })".formatted(gameId));

        assertThat(mutationTypename(admin, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
    }

    @Test
    void anAdminCancelsIt_andAMemberDoesNot() {
        assertRefused(member, "cancelGame(input: { gameId: %s })".formatted(gameId));

        assertThat(mutationTypename(admin, "cancelGame(input: { gameId: %s })".formatted(gameId)))
                .isEqualTo("CancelGameResponse");
    }

    @Test
    void anAdminNamesAnEditor_whoRunsItThen_andAMemberNamesNobody() {
        String nameTheMember = memberCall("addGameEditor", member);
        assertRefused(member, nameTheMember);
        assertThat(canManageEditors(member)).isFalse();
        assertThat(canManageEditors(admin)).isTrue();

        assertThat(mutationTypename(admin, nameTheMember)).isEqualTo("AddGameEditorResponse");

        assertThat(mutationTypename(member, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
    }

    @Test
    void anAdminGivesItAnOwner_andHasNoRoleInItAfterwards() {
        assertRefused(member, memberCall("transferGameOwnership", member));

        assertThat(mutationTypename(admin, memberCall("transferGameOwnership", member)))
                .isEqualTo("TransferGameOwnershipResponse");

        assertThat(jdbcTemplate.queryForList(
                        "SELECT user_id, role FROM game_member WHERE game_id = ?", Long.valueOf(gameId)))
                .containsExactly(Map.of("user_id", member.id(), "role", "OWNER"));
        assertThat(canManageEditors(admin)).isFalse();
        assertThat(canManageEditors(member)).isTrue();
    }

    private String memberCall(String mutation, Account target) {
        return "%s(input: { gameId: %s, userId: %d })".formatted(mutation, gameId, target.id());
    }

    private boolean canManageEditors(Account viewer) {
        return (boolean) field(body(viewer, RosterQueries.ofGame(gameId, "can(action: MANAGE_EDITORS)")), "game")
                .get("can");
    }

    private Map<String, Object> opened(Account viewer) {
        return field(body(viewer, RosterQueries.ofGame(gameId, "members(first: 5) { edges { node { id } } }")), "game");
    }

    private static List<String> gamesListedTo(Account viewer) {
        return viewer.tester()
                .document("query { games(input: { sportType: BASKETBALL }, first: 10) { edges { node { id } } } }")
                .execute()
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private List<String> gamesOfTheGroup(Account viewer) {
        return viewer.tester()
                .document("query { group(id: %s) { games(first: 10) { edges { node { id } } } } }".formatted(groupId))
                .execute()
                .path("group.games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }
}
