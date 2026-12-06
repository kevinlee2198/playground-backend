package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GroupMembershipNonMemberIntegrationTest extends AbstractIntegrationTest {

    private static final Map<String, String> NOT_FOUND =
            Map.of("__typename", "GroupNotFoundError", "message", "Group {groupId} not found", "groupId", "{groupId}");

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
        HttpGraphQlTester former = provisionedTester("gm-former");
        Long formerId = getCurrentUserId(former);
        fixtures.addGroupMember(groupId, formerId);
        assertThat(answer(admin, "removeGroupMember", groupId, formerId))
                .isEqualTo(Map.of("__typename", "RemoveGroupMemberResponse"));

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
