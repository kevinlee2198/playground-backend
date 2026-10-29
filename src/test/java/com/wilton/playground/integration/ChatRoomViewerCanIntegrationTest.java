package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * {@code ChatRoom.viewerCan} capability flags. Every case runs through the real batch permission path and
 * Cerbos. The parity tests assert the contract that matters to the client: a flag that is true means the
 * matching mutation succeeds.
 */
class ChatRoomViewerCanIntegrationTest extends AbstractIntegrationTest {

    private static final String VIEWER_CAN_SELECTION =
            "viewerCan { sendMessage addMember removeMember rename leave updateMemberRole }";

    @Test
    void groupRoomOwner_allManagementTrue_leaveFalse() {
        HttpGraphQlTester owner = provisionedTester("vc-owner");
        HttpGraphQlTester member = provisionedTester("vc-owner-member");
        String roomId = createGroupChat(owner, "Owner Room", getCurrentUserId(member));

        assertThat(viewerCan(owner, roomId)).isEqualTo(flags(true, true, true, true, false, true));
    }

    @Test
    void groupRoomOwner_trueFlagsSucceed_leaveFalseIsOwnerCannotLeave() {
        HttpGraphQlTester owner = provisionedTester("vc-par-owner");
        HttpGraphQlTester member = provisionedTester("vc-par-member");
        HttpGraphQlTester candidate = provisionedTester("vc-par-candidate");
        Long memberId = getCurrentUserId(member);
        Long candidateId = getCurrentUserId(candidate);
        makeMutualFollows(owner, getCurrentUserId(owner), candidate, candidateId);
        String roomId = createGroupChat(owner, "Parity Room", memberId);

        assertThat(viewerCan(owner, roomId)).isEqualTo(flags(true, true, true, true, false, true));

        assertThat(sendMessage(owner, roomId)).isEqualTo("SendChatMessageResponse");
        assertThat(addMember(owner, roomId, candidateId)).isEqualTo("AddChatRoomMemberResponse");
        assertThat(renameRoom(owner, roomId)).isEqualTo("RenameChatRoomResponse");
        assertThat(updateRole(owner, roomId, memberId, "ADMIN")).isEqualTo("UpdateChatRoomMemberRoleResponse");
        assertThat(removeMember(owner, roomId, candidateId)).isEqualTo("RemoveChatRoomMemberResponse");
        assertThat(leave(owner, roomId)).isEqualTo("OwnerCannotLeaveError");
    }

    @Test
    void groupRoomAdmin_manageButNotRoles_trueFlagsSucceed() {
        HttpGraphQlTester owner = provisionedTester("vc-adm-owner");
        HttpGraphQlTester admin = provisionedTester("vc-adm-admin");
        HttpGraphQlTester target = provisionedTester("vc-adm-target");
        Long adminId = getCurrentUserId(admin);
        Long targetId = getCurrentUserId(target);
        makeMutualFollows(admin, adminId, target, targetId);
        String roomId = createGroupChat(owner, "Admin Room", adminId);
        assertThat(updateRole(owner, roomId, adminId, "ADMIN")).isEqualTo("UpdateChatRoomMemberRoleResponse");

        assertThat(viewerCan(admin, roomId)).isEqualTo(flags(true, true, true, true, true, false));

        assertThat(sendMessage(admin, roomId)).isEqualTo("SendChatMessageResponse");
        assertThat(addMember(admin, roomId, targetId)).isEqualTo("AddChatRoomMemberResponse");
        assertThat(removeMember(admin, roomId, targetId)).isEqualTo("RemoveChatRoomMemberResponse");
        assertThat(renameRoom(admin, roomId)).isEqualTo("RenameChatRoomResponse");
        assertThat(leave(admin, roomId)).isEqualTo("LeaveChatRoomResponse");
    }

    @Test
    void groupRoomMember_sendAndLeaveTrue_managementFalse() {
        HttpGraphQlTester owner = provisionedTester("vc-mem-owner");
        HttpGraphQlTester member = provisionedTester("vc-mem-member");
        String roomId = createGroupChat(owner, "Member Room", getCurrentUserId(member));

        assertThat(viewerCan(member, roomId)).isEqualTo(flags(true, false, false, false, true, false));

        assertThat(sendMessage(member, roomId)).isEqualTo("SendChatMessageResponse");
        assertThat(leave(member, roomId)).isEqualTo("LeaveChatRoomResponse");
    }

    @Test
    void directMessage_mutualFollow_onlySendMessage() {
        HttpGraphQlTester alice = provisionedTester("vc-dm-alice");
        HttpGraphQlTester bob = provisionedTester("vc-dm-bob");
        Long aliceId = getCurrentUserId(alice);
        Long bobId = getCurrentUserId(bob);
        makeMutualFollows(alice, aliceId, bob, bobId);
        String roomId = createDirectMessage(alice, bobId);

        assertThat(viewerCan(alice, roomId)).isEqualTo(flags(true, false, false, false, false, false));
        assertThat(viewerCan(bob, roomId)).isEqualTo(flags(true, false, false, false, false, false));
        assertThat(sendMessage(alice, roomId)).isEqualTo("SendChatMessageResponse");
    }

    @Test
    void directMessage_brokenFollow_sendMessageFalse() {
        HttpGraphQlTester alice = provisionedTester("vc-brk-alice");
        HttpGraphQlTester bob = provisionedTester("vc-brk-bob");
        Long aliceId = getCurrentUserId(alice);
        Long bobId = getCurrentUserId(bob);
        makeMutualFollows(alice, aliceId, bob, bobId);
        String roomId = createDirectMessage(alice, bobId);

        alice.document("""
                        mutation { unfollowUser(input: { userId: %d }) { __typename } }
                        """.formatted(bobId))
                .execute()
                .path("unfollowUser.__typename")
                .entity(String.class)
                .isEqualTo("UnfollowUserResponse");

        assertThat(viewerCan(alice, roomId)).isEqualTo(flags(false, false, false, false, false, false));
        assertThat(sendMessage(alice, roomId)).isEqualTo("MutualFollowRequiredError");
    }

    @Test
    void leagueRoomAdmin_managementAllFalse_sendTrue() {
        HttpGraphQlTester admin = provisionedTester("vc-league-admin");
        createLeague(admin, "VC League");

        String roomId = onlyChatRoomId(admin);

        assertThat(viewerCan(admin, roomId)).isEqualTo(flags(true, false, false, false, false, false));
    }

    @Test
    void viewerCan_sendMessageFalse_onArchivedLeagueRoom() {
        HttpGraphQlTester admin = provisionedTester("vc-arch-admin");
        String leagueId = createLeague(admin, "VC Archived League");
        String roomId = onlyChatRoomId(admin);
        assertThat(viewerCan(admin, roomId)).isEqualTo(flags(true, false, false, false, false, false));

        archiveLeague(admin, leagueId);

        awaitSendMessageFalse(admin, roomId);
        assertThat(viewerCan(admin, roomId)).isEqualTo(flags(false, false, false, false, false, false));
        assertThat(sendMessage(admin, roomId)).isEqualTo("ChatRoomReadOnlyError");
    }

    @Test
    void viewerCan_sendMessageFalse_onArchivedCasualGroupRoom() {
        HttpGraphQlTester admin = provisionedTester("vc-arch-group-admin");
        String groupId = admin.document("""
                        mutation {
                          createGroup(input: { name: "VC Archived Group", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
        String roomId = onlyChatRoomId(admin);
        assertThat(viewerCan(admin, roomId)).isEqualTo(flags(true, false, false, false, false, false));

        admin.document("""
                        mutation { archiveGroup(groupId: %s) { __typename } }
                        """.formatted(groupId))
                .execute()
                .path("archiveGroup.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveGroupResponse");

        awaitSendMessageFalse(admin, roomId);
        assertThat(viewerCan(admin, roomId)).isEqualTo(flags(false, false, false, false, false, false));
        assertThat(sendMessage(admin, roomId)).isEqualTo("ChatRoomReadOnlyError");
    }

    @Test
    void casualGroupRoomAdmin_managementAllFalse() {
        HttpGraphQlTester admin = provisionedTester("vc-casual-admin");
        admin.document("""
                        mutation {
                          createGroup(input: { name: "VC Group", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """).execute().path("createGroup.group.id").hasValue();

        String roomId = onlyChatRoomId(admin);

        assertThat(viewerCan(admin, roomId)).isEqualTo(flags(true, false, false, false, false, false));
    }

    @Test
    void viewerCan_resolvesOnBothImplementersViaInterfaceSelection() {
        HttpGraphQlTester alice = provisionedTester("vc-impl-alice");
        HttpGraphQlTester bob = provisionedTester("vc-impl-bob");
        Long aliceId = getCurrentUserId(alice);
        Long bobId = getCurrentUserId(bob);
        makeMutualFollows(alice, aliceId, bob, bobId);
        String dmId = createDirectMessage(alice, bobId);
        String groupId = createGroupChat(alice, "Impl Room", bobId);

        alice.document("query { chatRoom(id: %s) { __typename viewerCan { sendMessage } } }".formatted(dmId))
                .execute()
                .path("chatRoom.__typename")
                .entity(String.class)
                .isEqualTo("DirectMessageChatRoom")
                .path("chatRoom.viewerCan.sendMessage")
                .entity(Boolean.class)
                .isEqualTo(true);
        alice.document("query { chatRoom(id: %s) { __typename viewerCan { sendMessage } } }".formatted(groupId))
                .execute()
                .path("chatRoom.__typename")
                .entity(String.class)
                .isEqualTo("GroupChatRoom")
                .path("chatRoom.viewerCan.sendMessage")
                .entity(Boolean.class)
                .isEqualTo(true);
    }

    @Test
    void canMessageField_removed() {
        HttpGraphQlTester alice = provisionedTester("vc-gone-alice");
        HttpGraphQlTester bob = provisionedTester("vc-gone-bob");
        Long aliceId = getCurrentUserId(alice);
        Long bobId = getCurrentUserId(bob);
        makeMutualFollows(alice, aliceId, bob, bobId);
        String roomId = createDirectMessage(alice, bobId);

        alice.document("query { chatRoom(id: %s) { ... on DirectMessageChatRoom { canMessage } } }".formatted(roomId))
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .anyMatch(error ->
                                error.getMessage() != null && error.getMessage().contains("FieldUndefined")));
    }

    // ---------------------------------------------------------------------

    private HttpGraphQlTester provisionedTester(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        provisionUser(tester);
        return tester;
    }

    private static Map<String, Boolean> flags(
            boolean sendMessage,
            boolean addMember,
            boolean removeMember,
            boolean rename,
            boolean leave,
            boolean updateMemberRole) {
        Map<String, Boolean> flags = new LinkedHashMap<>();
        flags.put("sendMessage", sendMessage);
        flags.put("addMember", addMember);
        flags.put("removeMember", removeMember);
        flags.put("rename", rename);
        flags.put("leave", leave);
        flags.put("updateMemberRole", updateMemberRole);
        return flags;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Boolean> viewerCan(HttpGraphQlTester tester, String roomId) {
        return tester.document("query { chatRoom(id: %s) { %s } }".formatted(roomId, VIEWER_CAN_SELECTION))
                .execute()
                .path("chatRoom.viewerCan")
                .entity(Map.class)
                .get();
    }

    private String onlyChatRoomId(HttpGraphQlTester tester) {
        return tester.document("query { chatRooms(first: 5) { edges { node { id } } } }")
                .execute()
                .path("chatRooms.edges[0].node.id")
                .entity(String.class)
                .get();
    }

    private String createGroupChat(HttpGraphQlTester tester, String name, Long... memberIds) {
        StringBuilder ids = new StringBuilder();
        for (Long id : memberIds) {
            ids.append(ids.isEmpty() ? "" : ", ").append(id);
        }
        return tester.document("""
                        mutation {
                          createGroupChat(input: { name: "%s", userIds: [%s] }) {
                            ... on CreateGroupChatResponse { chatRoom { id } }
                          }
                        }
                        """.formatted(name, ids))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
    }

    private String createDirectMessage(HttpGraphQlTester tester, Long otherUserId) {
        return tester.document("""
                        mutation {
                          createDirectMessage(input: { userId: %d }) {
                            ... on CreateDirectMessageResponse { chatRoom { id } }
                          }
                        }
                        """.formatted(otherUserId))
                .execute()
                .path("createDirectMessage.chatRoom.id")
                .entity(String.class)
                .get();
    }

    /** The archive listener runs after commit, so wait for it to reach the room's read-only state. */
    private void awaitSendMessageFalse(HttpGraphQlTester tester, String roomId) {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() ->
                        assertThat(viewerCan(tester, roomId).get("sendMessage")).isFalse());
    }

    private void archiveLeague(HttpGraphQlTester admin, String leagueId) {
        admin.document("""
                        mutation { archiveLeague(leagueId: "%s") { __typename } }
                        """.formatted(leagueId))
                .execute()
                .path("archiveLeague.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveLeagueResponse");
    }

    private String createLeague(HttpGraphQlTester admin, String name) {
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        return fixtures.createLeague(fixtures.createOrganization(name + " Org"), name, "PUBLIC");
    }

    private String sendMessage(HttpGraphQlTester tester, String roomId) {
        return typename(tester, "sendChatMessage", """
                mutation {
                  sendChatMessage(input: { textMessage: { chatRoomId: %s, content: "hello" } }) { __typename }
                }
                """.formatted(roomId));
    }

    private String addMember(HttpGraphQlTester tester, String roomId, Long userId) {
        return typename(tester, "addChatRoomMember", """
                mutation {
                  addChatRoomMember(input: { chatRoomId: %s, userId: %d }) { __typename }
                }
                """.formatted(roomId, userId));
    }

    private String removeMember(HttpGraphQlTester tester, String roomId, Long userId) {
        return typename(tester, "removeChatRoomMember", """
                mutation {
                  removeChatRoomMember(input: { chatRoomId: %s, userId: %d }) { __typename }
                }
                """.formatted(roomId, userId));
    }

    private String renameRoom(HttpGraphQlTester tester, String roomId) {
        return typename(tester, "renameChatRoom", """
                mutation {
                  renameChatRoom(input: { chatRoomId: %s, name: "Renamed" }) { __typename }
                }
                """.formatted(roomId));
    }

    private String updateRole(HttpGraphQlTester tester, String roomId, Long userId, String role) {
        return typename(tester, "updateChatRoomMemberRole", """
                mutation {
                  updateChatRoomMemberRole(input: { chatRoomId: %s, userId: %d, role: %s }) { __typename }
                }
                """.formatted(roomId, userId, role));
    }

    private String leave(HttpGraphQlTester tester, String roomId) {
        return typename(tester, "leaveChatRoom", """
                mutation {
                  leaveChatRoom(input: { chatRoomId: %s }) { __typename }
                }
                """.formatted(roomId));
    }

    private String typename(HttpGraphQlTester tester, String field, String document) {
        return tester.document(document)
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .get();
    }
}
