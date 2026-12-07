package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class GroupMembershipNonMemberIntegrationTest extends AbstractIntegrationTest {

    private static final Map<String, String> NOT_FOUND =
            Map.of("__typename", "GroupNotFoundError", "message", "Group {groupId} not found", "groupId", "{groupId}");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private GroupTestFixtures fixtures;
    private Long adminId;
    private Long memberId;
    private Long peerId;
    private Long outsiderId;
    private String groupId;
    private String missingGroupId;

    @BeforeEach
    void seedGroup() {
        admin = provisionedTester("gm-admin");
        member = provisionedTester("gm-member");
        stranger = provisionedTester("gm-stranger");
        adminId = getCurrentUserId(admin);
        memberId = getCurrentUserId(member);
        peerId = getCurrentUserId(provisionedTester("gm-peer"));
        outsiderId = getCurrentUserId(provisionedTester("gm-outsider"));

        fixtures = new GroupTestFixtures(admin);
        groupId = fixtures.createGroup("Members Only");
        fixtures.addGroupMember(groupId, memberId);
        fixtures.addGroupMember(groupId, peerId);
        missingGroupId = String.valueOf(Long.parseLong(groupId) + 1_000_000);
    }

    @ParameterizedTest
    @ValueSource(strings = {"promoteToGroupAdmin", "demoteFromGroupAdmin", "removeGroupMember", "addGroupMember"})
    void stranger_getsTheMissingGroupAnswer_whateverTheGroupAndTarget(String mutation) {
        Map<String, String> onMember = answer(stranger, mutation, groupId, memberId);
        Map<String, String> onOutsider = answer(stranger, mutation, groupId, outsiderId);
        Map<String, String> onMissingGroup = answer(stranger, mutation, missingGroupId, memberId);

        assertThat(List.of(onMember, onOutsider, onMissingGroup)).containsOnly(NOT_FOUND);
    }

    @Test
    void departedMember_promotingAMember_getsTheMissingGroupAnswer() {
        HttpGraphQlTester former = departedMember();

        assertThat(answer(former, "promoteToGroupAdmin", groupId, memberId)).isEqualTo(NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(strings = {"promoteToGroupAdmin", "demoteFromGroupAdmin", "removeGroupMember"})
    void plainMember_onRealMember_getsInsufficientGroupRole(String mutation) {
        assertThat(answer(member, mutation, groupId, peerId)).containsEntry("__typename", "InsufficientGroupRoleError");
    }

    @ParameterizedTest
    @ValueSource(strings = {"promoteToGroupAdmin", "demoteFromGroupAdmin", "removeGroupMember"})
    void admin_onNonMember_getsGroupNotFound(String mutation) {
        assertThat(answer(admin, mutation, groupId, outsiderId)).containsEntry("__typename", "GroupNotFoundError");
    }

    @ParameterizedTest
    @ValueSource(strings = {"demoteFromGroupAdmin", "removeGroupMember"})
    void soleAdmin_onSelf_getsLastAdminError(String mutation) {
        assertThat(answer(admin, mutation, groupId, adminId)).containsEntry("__typename", "LastAdminError");
    }

    @ParameterizedTest
    @ValueSource(strings = {"promoteToGroupAdmin", "demoteFromGroupAdmin", "removeGroupMember"})
    void admin_onMember_succeeds(String mutation) {
        if (mutation.equals("demoteFromGroupAdmin")) {
            fixtures.promoteToGroupAdmin(groupId, memberId);
        }
        assertThat(answer(admin, mutation, groupId, memberId)).containsEntry("__typename", responseType(mutation));
    }

    @ParameterizedTest
    @ValueSource(strings = {"updateGroup", "archiveGroup"})
    void stranger_writingTheGroup_getsTheMissingGroupAnswer_activeOrArchived(String mutation) {
        Map<String, String> onActiveGroup = writeAnswer(stranger, mutation, groupId);
        archiveAsAdmin();
        Map<String, String> onArchivedGroup = writeAnswer(stranger, mutation, groupId);
        Map<String, String> onMissingGroup = writeAnswer(stranger, mutation, missingGroupId);

        assertThat(List.of(onActiveGroup, onArchivedGroup, onMissingGroup)).containsOnly(NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(strings = {"updateGroup", "archiveGroup"})
    void departedMember_writingTheGroup_getsTheMissingGroupAnswer_activeOrArchived(String mutation) {
        HttpGraphQlTester former = departedMember();

        Map<String, String> onActiveGroup = writeAnswer(former, mutation, groupId);
        archiveAsAdmin();
        Map<String, String> onArchivedGroup = writeAnswer(former, mutation, groupId);

        assertThat(List.of(onActiveGroup, onArchivedGroup)).containsOnly(NOT_FOUND);
    }

    @Test
    void strangerAndDepartedMember_updatingNothing_getTheMissingGroupAnswer() {
        HttpGraphQlTester former = departedMember();

        assertThat(List.of(
                        emptyUpdateAnswer(stranger, groupId),
                        emptyUpdateAnswer(former, groupId),
                        emptyUpdateAnswer(stranger, missingGroupId)))
                .containsOnly(NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(strings = {"updateGroup", "archiveGroup"})
    void plainMember_writingTheGroup_getsInsufficientGroupRole_activeOrArchived(String mutation) {
        Map<String, String> onActiveGroup = writeAnswer(member, mutation, groupId);
        archiveAsAdmin();
        Map<String, String> onArchivedGroup = writeAnswer(member, mutation, groupId);

        assertThat(List.of(onActiveGroup, onArchivedGroup))
                .allSatisfy(answer -> assertThat(answer)
                        .containsEntry("__typename", "InsufficientGroupRoleError")
                        .containsEntry("deniedGroupId", "{groupId}"));
    }

    @Test
    void admin_updateGroup_persistsTheChange() {
        assertThat(answerTo(
                        admin,
                        "updateGroup",
                        "input: { groupId: %s, name: \"Renamed\", description: \"Changed\" }".formatted(groupId),
                        groupId))
                .isEqualTo(Map.of("__typename", "UpdateGroupResponse"));

        assertThat(groupRow()).containsEntry("name", "Renamed").containsEntry("description", "Changed");
    }

    @Test
    void stranger_writes_leaveTheGroupAndItsArchiveCascadeUntouched() {
        Long invitationId = sendGroupInvitation(outsiderId);
        Long linkId = createGroupInviteLink();
        Long seriesId = Long.parseLong(fixtures.createGameSeries(groupId));
        Long gameId = createScheduledGame(seriesId);
        List<Map<String, Object>> before = groupAndCascadeState(invitationId, linkId, seriesId, gameId);

        writeAnswer(stranger, "updateGroup", groupId);
        writeAnswer(stranger, "archiveGroup", groupId);

        assertThat(before.get(0)).containsEntry("name", "Members Only").containsEntry("status", "ACTIVE");
        assertThat(before.get(1)).containsEntry("status", "SENT");
        assertThat(before.get(2)).containsEntry("revoked_at", null);
        assertThat(before.get(3)).containsEntry("status", "ACTIVE");
        assertThat(before.get(4)).containsEntry("game_status", "SCHEDULED");
        assertThat(groupAndCascadeState(invitationId, linkId, seriesId, gameId)).isEqualTo(before);
    }

    private void archiveAsAdmin() {
        assertThat(answerTo(admin, "archiveGroup", "groupId: " + groupId, groupId))
                .isEqualTo(Map.of("__typename", "ArchiveGroupResponse"));
    }

    private Map<String, String> writeAnswer(HttpGraphQlTester caller, String mutation, String targetGroupId) {
        String arguments = mutation.equals("updateGroup")
                ? "input: { groupId: %s, name: \"Renamed\", description: \"Changed\", timezone: \"Not/AZone\","
                        + " expectedVersion: 99 }"
                : "groupId: %s";
        return answerTo(caller, mutation, arguments.formatted(targetGroupId), targetGroupId);
    }

    private Map<String, String> emptyUpdateAnswer(HttpGraphQlTester caller, String targetGroupId) {
        return answerTo(caller, "updateGroup", "input: { groupId: %s }".formatted(targetGroupId), targetGroupId);
    }

    private HttpGraphQlTester departedMember() {
        HttpGraphQlTester former = provisionedTester("gm-former");
        Long formerId = getCurrentUserId(former);
        fixtures.addGroupMember(groupId, formerId);
        assertThat(answer(admin, "removeGroupMember", groupId, formerId))
                .isEqualTo(Map.of("__typename", "RemoveGroupMemberResponse"));
        return former;
    }

    private Map<String, String> answerTo(
            HttpGraphQlTester caller, String mutation, String arguments, String targetGroupId) {
        GraphQlTester.Response response =
                caller.document("""
                        mutation { %s(%s) {
                          __typename
                          ... on Error { message }
                          ... on GroupNotFoundError { groupId }
                          ... on InsufficientGroupRoleError { deniedGroupId: groupId }
                        } }
                        """.formatted(mutation, arguments)).execute();
        assertThat(response.returnResponse().toMap()).containsOnlyKeys("data");
        return normalized(
                response.path(mutation)
                        .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                        .get(),
                targetGroupId);
    }

    private Long sendGroupInvitation(Long inviteeId) {
        return Long.parseLong(admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { groupId: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(groupId, inviteeId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get());
    }

    private Long createGroupInviteLink() {
        return Long.parseLong(admin.document("""
                        mutation { createInviteLink(input: { owner: { groupId: %s } }) {
                          ... on CreateInviteLinkResponse { inviteLink { id } }
                        } }
                        """.formatted(groupId))
                .execute()
                .path("createInviteLink.inviteLink.id")
                .entity(String.class)
                .get());
    }

    private Long createScheduledGame(Long seriesId) {
        LocalDate occurrence = jdbcTemplate.queryForObject(
                "select (dtstart at time zone 'America/New_York')::date from game_series where id = ?",
                LocalDate.class,
                seriesId);
        return Long.parseLong(admin.document("""
                        mutation { createGameFromSeriesOccurrence(input: { seriesId: %d, occurrenceDate: "%s" }) {
                          ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                        } }
                        """.formatted(seriesId, occurrence))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get());
    }

    private List<Map<String, Object>> groupAndCascadeState(Long invitationId, Long linkId, Long seriesId, Long gameId) {
        return List.of(
                groupRow(),
                jdbcTemplate.queryForMap("select status from invitation where id = ?", invitationId),
                jdbcTemplate.queryForMap("select revoked_at, revoked_by_id from invite_link where id = ?", linkId),
                jdbcTemplate.queryForMap("select status from game_series where id = ?", seriesId),
                jdbcTemplate.queryForMap("select game_status from game where id = ?", gameId));
    }

    private Map<String, Object> groupRow() {
        return jdbcTemplate.queryForMap(
                "select name, description, status, version from casual_group where id = ?", Long.parseLong(groupId));
    }

    private static String responseType(String mutation) {
        return mutation.substring(0, 1).toUpperCase() + mutation.substring(1) + "Response";
    }

    private Map<String, String> answer(HttpGraphQlTester caller, String mutation, String targetGroupId, Long userId) {
        String target = mutation.equals("addGroupMember") ? "recipient: { userId: %d }" : "userId: %d";
        String lastAdminFragment = mutation.equals("demoteFromGroupAdmin") || mutation.equals("removeGroupMember")
                ? "... on LastAdminError { groupId }"
                : "";
        Map<String, Object> raw = caller.document(
                        """
                        mutation { %s(input: { groupId: %s, %s }) {
                          __typename
                          ... on Error { message }
                          ... on GroupNotFoundError { groupId }
                          ... on InsufficientGroupRoleError { deniedGroupId: groupId }
                          %s
                        } }
                        """.formatted(mutation, targetGroupId, target.formatted(userId), lastAdminFragment))
                .execute()
                .path(mutation)
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
        return normalized(raw, targetGroupId);
    }

    private static Map<String, String> normalized(Map<String, Object> raw, String targetGroupId) {
        Map<String, String> normalized = new HashMap<>();
        raw.forEach((key, value) -> {
            String text = String.valueOf(value);
            normalized.put(
                    key,
                    text.equals(targetGroupId)
                            ? "{groupId}"
                            : text.replace("Group " + targetGroupId + " ", "Group {groupId} "));
        });
        return normalized;
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
