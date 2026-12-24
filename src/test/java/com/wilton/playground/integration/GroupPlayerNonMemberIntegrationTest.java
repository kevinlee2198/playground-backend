package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.GraphQlResponse;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class GroupPlayerNonMemberIntegrationTest extends AbstractIntegrationTest {

    private static final String CREATE = "createGroupPlaceholderPlayer";
    private static final String UPDATE = "updateGroupPlaceholderPlayer";
    private static final String DELETE = "deleteGroupPlaceholderPlayer";
    private static final String REMOVE = "removeGroupPlayer";

    private static final Map<String, String> GROUP_NOT_FOUND =
            Map.of("__typename", "GroupNotFoundError", "message", "Group {groupId} not found", "groupId", "{groupId}");
    private static final Map<String, String> PLAYER_NOT_FOUND = Map.of(
            "__typename",
            "GroupPlayerNotFoundError",
            "message",
            "GroupPlayer {playerId} not found",
            "playerId",
            "{playerId}");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private GroupTestFixtures fixtures;
    private String groupId;
    private String placeholderId;
    private String realUserPlayerId;
    private String missingGroupId;
    private String missingPlayerId;

    @BeforeEach
    void seedGroup() {
        admin = provisionedTester("gp-admin");
        member = provisionedTester("gp-member");
        stranger = provisionedTester("gp-stranger");
        Long memberId = getCurrentUserId(member);

        fixtures = new GroupTestFixtures(admin);
        groupId = fixtures.createGroup("Members Only");
        fixtures.addGroupMember(groupId, memberId);
        placeholderId = placeholderNotNumberedLikeTheGroup("Ringer");
        realUserPlayerId = placeholderNotNumberedLikeTheGroup("Regular");
        jdbcTemplate.update(
                "update group_player set user_id = ? where id = ?", memberId, Long.parseLong(realUserPlayerId));
        missingGroupId = String.valueOf(Long.parseLong(groupId) + 1_000_000);
        missingPlayerId = String.valueOf(Long.parseLong(realUserPlayerId) + 1_000_000);
        assertThat(groupId).isNotIn(placeholderId, realUserPlayerId);
    }

    private String placeholderNotNumberedLikeTheGroup(String displayName) {
        String playerId = fixtures.createPlaceholderPlayer(groupId, displayName);
        if (!playerId.equals(groupId)) {
            return playerId;
        }
        jdbcTemplate.update("delete from group_player where id = ?", Long.parseLong(playerId));
        return fixtures.createPlaceholderPlayer(groupId, displayName);
    }

    @Test
    void stranger_create_getsTheMissingGroupAnswer_onRealArchivedAndMissingGroups() {
        String archivedGroupId = fixtures.createGroup("Archived");
        archiveGroup(archivedGroupId);

        Map<String, String> onRealGroup = answer(stranger, CREATE, groupId);
        Map<String, String> onArchivedGroup = answer(stranger, CREATE, archivedGroupId);
        Map<String, String> onMissingGroup = answer(stranger, CREATE, missingGroupId);

        assertThat(List.of(onRealGroup, onArchivedGroup, onMissingGroup)).containsOnly(GROUP_NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(strings = {UPDATE, DELETE, REMOVE})
    void stranger_getsTheMissingPlayerAnswer_onRealArchivedAndMissingPlayers(String mutation) {
        assertThat(answer(stranger, mutation, missingPlayerId)).isEqualTo(PLAYER_NOT_FOUND);
        assertMissingPlayerAnswerOnRealPlayers(stranger, mutation);
        archiveGroup(groupId);
        assertMissingPlayerAnswerOnRealPlayers(stranger, mutation);
    }

    @Test
    void stranger_updateWithoutDisplayName_getsTheMissingPlayerAnswer() {
        for (String playerId : List.of(placeholderId, realUserPlayerId, missingPlayerId)) {
            GraphQlResponse response =
                    send(stranger, UPDATE, "updateGroupPlaceholderPlayer(input: { playerId: %s })".formatted(playerId));
            assertMissingPlayerAnswer(response, UPDATE, playerId);
        }
    }

    @Test
    void stranger_onRemovedPlayers_getsTheMissingPlayerAnswer() {
        for (String playerId : List.of(placeholderId, realUserPlayerId)) {
            assertThat(answer(admin, REMOVE, playerId)).containsEntry("__typename", "RemoveGroupPlayerResponse");
        }

        for (String mutation : List.of(UPDATE, DELETE, REMOVE)) {
            assertMissingPlayerAnswerOnRealPlayers(stranger, mutation);
        }
    }

    @Test
    void departedAdmin_getsTheMissingAnswers_onAllFourMutations() {
        HttpGraphQlTester former = provisionedTester("gp-former");
        Long formerId = getCurrentUserId(former);
        fixtures.addGroupMember(groupId, formerId);
        fixtures.promoteToGroupAdmin(groupId, formerId);
        assertThat(former.document("mutation { leaveGroup(groupId: %s) { __typename } }".formatted(groupId))
                        .execute()
                        .path("leaveGroup.__typename")
                        .entity(String.class)
                        .get())
                .isEqualTo("LeaveGroupResponse");

        assertThat(answer(former, CREATE, groupId)).isEqualTo(GROUP_NOT_FOUND);
        for (String mutation : List.of(UPDATE, DELETE, REMOVE)) {
            assertMissingPlayerAnswerOnRealPlayers(former, mutation);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {CREATE, UPDATE, DELETE, REMOVE})
    void plainMember_getsInsufficientGroupRole_onActiveAndArchivedGroups(String mutation) {
        String target = mutation.equals(CREATE) ? groupId : placeholderId;

        Map<String, String> onActive = answer(member, mutation, target);
        archiveGroup(groupId);
        Map<String, String> onArchived = answer(member, mutation, target);

        assertThat(onActive).containsEntry("__typename", "InsufficientGroupRoleError");
        assertThat(onArchived).isEqualTo(onActive);
    }

    @ParameterizedTest
    @ValueSource(strings = {CREATE, UPDATE, DELETE, REMOVE})
    void admin_succeedsOnActiveGroup_andGetsGroupArchivedOnArchivedGroup(String mutation) {
        String target = mutation.equals(CREATE) ? groupId : placeholderId;
        String archivedGroupId = fixtures.createGroup("Archived");
        String archivedTarget =
                mutation.equals(CREATE) ? archivedGroupId : fixtures.createPlaceholderPlayer(archivedGroupId, "Ringer");
        archiveGroup(archivedGroupId);

        assertThat(answer(admin, mutation, target)).containsEntry("__typename", responseType(mutation));
        GraphQlResponse onArchived = fullResponse(admin, mutation, archivedTarget);
        assertThat(onArchived.field(mutation + ".__typename").<String>getValue())
                .isEqualTo("GroupArchivedError");
        assertThat(onArchived.field(mutation + ".archivedGroupId").<String>getValue())
                .isEqualTo(archivedGroupId);
    }

    @Test
    void admin_onRealUserPlayer_keepsTheRealUserAndAlreadyRemovedAnswers() {
        assertThat(fullResponse(admin, UPDATE, realUserPlayerId).getErrors())
                .singleElement()
                .satisfies(error -> assertThat(error.getExtensions()).containsEntry("classification", "BAD_REQUEST"));
        assertThat(fullResponse(admin, DELETE, realUserPlayerId).getErrors())
                .singleElement()
                .satisfies(error -> assertThat(error.getExtensions()).containsEntry("classification", "BAD_REQUEST"));

        for (int attempt = 0; attempt < 2; attempt++) {
            assertThat(answer(admin, REMOVE, realUserPlayerId))
                    .containsEntry("__typename", "RemoveGroupPlayerResponse")
                    .containsEntry("player", "{id=" + realUserPlayerId + ", displayName=Regular, status=REMOVED}");
        }
    }

    @Test
    void stranger_attemptsChangeNothing() {
        for (String mutation : List.of(UPDATE, DELETE, REMOVE)) {
            answer(stranger, mutation, placeholderId);
            answer(stranger, mutation, realUserPlayerId);
        }
        answer(stranger, CREATE, groupId);

        assertThat(jdbcTemplate.queryForList(
                        "select id, display_name, status from group_player where group_id = ? order by id",
                        Long.parseLong(groupId)))
                .containsExactly(
                        Map.of("id", Long.parseLong(placeholderId), "display_name", "Ringer", "status", "ACTIVE"),
                        Map.of("id", Long.parseLong(realUserPlayerId), "display_name", "Regular", "status", "ACTIVE"));
    }

    private void assertMissingPlayerAnswerOnRealPlayers(HttpGraphQlTester caller, String mutation) {
        for (String playerId : List.of(placeholderId, realUserPlayerId)) {
            assertMissingPlayerAnswer(fullResponse(caller, mutation, playerId), mutation, playerId);
        }
    }

    private void assertMissingPlayerAnswer(GraphQlResponse response, String mutation, String playerId) {
        assertThat(response.toMap().toString()).doesNotContainPattern(wholeWord(groupId));
        assertThat(normalized(response, mutation, playerId)).isEqualTo(PLAYER_NOT_FOUND);
    }

    private static Pattern wholeWord(String id) {
        return Pattern.compile("\\b" + Pattern.quote(id) + "\\b");
    }

    private void archiveGroup(String id) {
        assertThat(admin.document("mutation { archiveGroup(groupId: %s) { __typename } }".formatted(id))
                        .execute()
                        .path("archiveGroup.__typename")
                        .entity(String.class)
                        .get())
                .isEqualTo("ArchiveGroupResponse");
    }

    private Map<String, String> answer(HttpGraphQlTester caller, String mutation, String targetId) {
        return normalized(fullResponse(caller, mutation, targetId), mutation, targetId);
    }

    private static Map<String, String> normalized(GraphQlResponse response, String mutation, String targetId) {
        assertThat(response.toMap()).containsOnlyKeys("data");
        Map<String, Object> raw = response.field(mutation).getValue();
        String token = mutation.equals(CREATE) ? "{groupId}" : "{playerId}";
        String messagePrefix = mutation.equals(CREATE) ? "Group " : "GroupPlayer ";
        Map<String, String> normalized = new HashMap<>();
        raw.forEach((key, value) -> {
            String text = String.valueOf(value);
            normalized.put(
                    key,
                    text.equals(targetId)
                            ? token
                            : text.replace(messagePrefix + targetId + " ", messagePrefix + token + " "));
        });
        return normalized;
    }

    private GraphQlResponse fullResponse(HttpGraphQlTester caller, String mutation, String targetId) {
        return send(caller, mutation, call(mutation, targetId));
    }

    private static GraphQlResponse send(HttpGraphQlTester caller, String mutation, String call) {
        return caller.document("""
                        mutation { %s {
                          __typename
                          ... on Error { message }
                          ... on %s
                          ... on %s
                          ... on InsufficientGroupRoleError { deniedGroupId: groupId }
                          ... on GroupArchivedError { archivedGroupId: groupId }
                        } }
                        """.formatted(
                        call, responseType(mutation) + responseSelection(mutation), notFoundSelection(mutation)))
                .execute()
                .returnResponse();
    }

    private static String call(String mutation, String targetId) {
        String template =
                switch (mutation) {
                    case CREATE -> "createGroupPlaceholderPlayer(input: { groupId: %s, displayName: \"Ringer\" })";
                    case UPDATE -> "updateGroupPlaceholderPlayer(input: { playerId: %s, displayName: \"Renamed\" })";
                    case DELETE -> "deleteGroupPlaceholderPlayer(playerId: %s)";
                    default -> "removeGroupPlayer(input: { playerId: %s })";
                };
        return template.formatted(targetId);
    }

    private static String responseSelection(String mutation) {
        return mutation.equals(DELETE) ? " { id }" : " { player { id displayName status } }";
    }

    private static String notFoundSelection(String mutation) {
        return mutation.equals(CREATE) ? "GroupNotFoundError { groupId }" : "GroupPlayerNotFoundError { playerId }";
    }

    private static String responseType(String mutation) {
        return mutation.substring(0, 1).toUpperCase() + mutation.substring(1) + "Response";
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
