package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class ChatRefusalsIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String NO_SUCH_ID = "0";

    private record Refusal(String why, Account caller, String call) {}

    private Account owner;
    private Account admin;
    private Account otherAdmin;
    private Account member;
    private Account stranger;
    private Account newcomer;
    private String group;
    private String direct;

    @BeforeEach
    void aGroupAndADirectChat() {
        owner = account("crf-owner");
        admin = account("crf-admin");
        otherAdmin = account("crf-other-admin");
        member = account("crf-member");
        stranger = account("crf-stranger");
        newcomer = account("crf-newcomer");
        for (Account other : List.of(admin, otherAdmin, member)) {
            followEachOther(owner, other);
        }
        group = createdRoom(
                "createGroupChat(input: { requestId: \"%s\", name: \"Weekend\", userIds: %s })"
                        .formatted(
                                UUID.randomUUID(),
                                Stream.of(admin, otherAdmin, member)
                                        .map(Account::id)
                                        .toList()),
                "CreateGroupChatResponse");
        direct = createdRoom(
                "createDirectMessage(input: { userId: %s })".formatted(member.id()), "CreateDirectMessageResponse");
        for (Account promoted : List.of(admin, otherAdmin)) {
            assertThat(typename(owner, changeRole(group, promoted, "ADMIN")))
                    .isEqualTo("UpdateChatRoomMemberRoleResponse");
        }
    }

    @Test
    void aChatOfOtherPeople_isReadLikeNoChat() {
        List<String> chats = List.of(group, direct, leagueRoom());

        assertSoftly(softly -> {
            for (HttpGraphQlTester outsider : List.of(stranger.tester(), graphQlTester)) {
                Map<String, Object> noChat = readChat(outsider, NO_SUCH_ID);
                softly.assertThat(noChat).containsKey("errors");
                for (String chat : chats) {
                    softly.assertThat(readChat(outsider, chat)).isEqualTo(noChat);
                }
            }
            for (String chat : List.of(group, direct)) {
                softly.assertThat(readChat(member.tester(), chat))
                        .isEqualTo(Map.of("data", Map.of("chatRoom", Map.of("id", chat))));
            }
        });
    }

    @Test
    void adding() {
        for (Account caller : List.of(owner, admin, member, stranger)) {
            followEachOther(caller, newcomer);
        }

        assertRefused(
                new Refusal("only a member", member, add(group, newcomer)),
                new Refusal("not in the chat", stranger, add(group, newcomer)),
                new Refusal("no such chat", owner, add(NO_SUCH_ID, newcomer)),
                new Refusal("a direct chat", owner, add(direct, newcomer)),
                new Refusal("a league's chat", owner, add(leagueRoom(), newcomer)));

        assertThat(typename(admin, add(group, newcomer))).isEqualTo("AddChatRoomMembersResponse");
    }

    @Test
    void removing() {
        assertRefused(
                new Refusal("only a member", member, remove(group, admin)),
                new Refusal("not in the chat", stranger, remove(group, member)),
                new Refusal("an admin removes an admin", admin, remove(group, otherAdmin)),
                new Refusal("an admin removes the owner", admin, remove(group, owner)),
                new Refusal("the owner removes themselves", owner, remove(group, owner)),
                new Refusal("the person is not in the chat", owner, remove(group, stranger)),
                new Refusal("no such chat", owner, remove(NO_SUCH_ID, member)),
                new Refusal("a direct chat", owner, remove(direct, member)),
                new Refusal("a league's chat", owner, remove(leagueRoom(), owner)));

        assertThat(typename(admin, remove(group, member))).isEqualTo("RemoveChatRoomMemberResponse");
        assertThat(typename(owner, remove(group, otherAdmin))).isEqualTo("RemoveChatRoomMemberResponse");
        assertRefused(new Refusal("the person is gone already", admin, remove(group, member)));
    }

    @Test
    void aRefusedRoleChange_answersRefused() {
        assertRefused(
                new Refusal("an admin promotes", admin, changeRole(group, member, "ADMIN")),
                new Refusal("an admin demotes", admin, changeRole(group, otherAdmin, "MEMBER")),
                new Refusal("an admin makes themselves owner", admin, changeRole(group, admin, "OWNER")),
                new Refusal("an admin asks for the role a member has", admin, changeRole(group, member, "MEMBER")),
                new Refusal("not in the chat", stranger, changeRole(group, member, "ADMIN")),
                new Refusal("the owner makes themselves the owner", owner, changeRole(group, owner, "OWNER")),
                new Refusal("the owner makes themselves an admin", owner, changeRole(group, owner, "ADMIN")),
                new Refusal("the owner makes themselves a member", owner, changeRole(group, owner, "MEMBER")),
                new Refusal("the person is not in the chat", owner, changeRole(group, stranger, "ADMIN")),
                new Refusal("no such chat", owner, changeRole(NO_SUCH_ID, member, "ADMIN")),
                new Refusal("a direct chat", owner, changeRole(direct, member, "ADMIN")),
                new Refusal("a league's chat", owner, changeRole(leagueRoom(), owner, "OWNER")));
        assertThat(rolesIn(group))
                .isEqualTo(Map.of(
                        owner.id(), "OWNER", admin.id(), "ADMIN", otherAdmin.id(), "ADMIN", member.id(), "MEMBER"));

        assertThat(typename(owner, changeRole(group, member, "ADMIN"))).isEqualTo("UpdateChatRoomMemberRoleResponse");
        assertThat(typename(owner, changeRole(group, otherAdmin, "MEMBER")))
                .isEqualTo("UpdateChatRoomMemberRoleResponse");
    }

    @Test
    void theRoleThePersonHasAlready_worked() {
        Map<Long, String> before = rolesIn(group);

        for (Account person : List.of(admin, member)) {
            String role = before.get(person.id());
            assertThat(mutation(
                            owner,
                            changeRole(group, person, role),
                            "... on UpdateChatRoomMemberRoleResponse { member { role } previousOwner { role } }"))
                    .containsEntry("__typename", "UpdateChatRoomMemberRoleResponse")
                    .containsEntry("member", Map.of("role", role))
                    .containsEntry("previousOwner", null);
        }

        assertThat(rolesIn(group)).isEqualTo(before);
    }

    @Test
    void leaving() {
        assertRefused(
                new Refusal("the owner", owner, leave(group)),
                new Refusal("not in the chat", stranger, leave(group)),
                new Refusal("no such chat", member, leave(NO_SUCH_ID)),
                new Refusal("a direct chat", member, leave(direct)),
                new Refusal("a league's chat", owner, leave(leagueRoom())));

        assertThat(typename(member, leave(group))).isEqualTo("LeaveChatRoomResponse");
        assertRefused(new Refusal("left already", member, leave(group)));
    }

    @Test
    void renaming() {
        assertRefused(
                new Refusal("only a member", member, rename(group)),
                new Refusal("not in the chat", stranger, rename(group)),
                new Refusal("no such chat", owner, rename(NO_SUCH_ID)),
                new Refusal("a direct chat", owner, rename(direct)),
                new Refusal("a league's chat", owner, rename(leagueRoom())),
                new Refusal("a group's chat", owner, rename(casualGroupRoom())));

        assertThat(typename(admin, rename(group))).isEqualTo("RenameChatRoomResponse");
        assertThat(typename(admin, rename(group))).as("the same name again").isEqualTo("RenameChatRoomResponse");
    }

    @Test
    void sending() {
        assertRefused(
                new Refusal("not in the chat", stranger, send(group)),
                new Refusal("no such chat", member, send(NO_SUCH_ID)));

        assertThat(typename(member, send(group))).isEqualTo("SendChatMessageResponse");
    }

    @Test
    void replying() {
        assertRefused(
                new Refusal("to a message of another chat", member, reply(direct, sentText(member, group))),
                new Refusal("to a line of the app", member, reply(group, systemLine())),
                new Refusal("to no such message", member, reply(group, NO_SUCH_ID)));

        assertThat(typename(member, reply(direct, sentText(owner, direct)))).isEqualTo("SendChatMessageResponse");
    }

    @Test
    void editing() {
        String text = sentText(member);

        assertRefused(
                new Refusal("somebody else's", owner, edit(text)),
                new Refusal("not in the chat", stranger, edit(text)),
                new Refusal("no such message", member, edit(NO_SUCH_ID)),
                new Refusal("a line of the app", owner, edit(systemLine())));

        assertThat(typename(member, edit(text))).isEqualTo("UpdateChatMessageResponse");
        assertThat(typename(owner, remove(group, member))).isEqualTo("RemoveChatRoomMemberResponse");
        assertRefused(new Refusal("no longer in the chat", member, edit(text)));
    }

    @Test
    void deleting() {
        String text = sentText(member);

        assertRefused(
                new Refusal("somebody else's", member, delete(sentText(owner))),
                new Refusal("not in the chat", stranger, delete(text)));

        assertThat(typename(member, delete(text))).isEqualTo("DeleteChatMessageResponse");
        assertThat(typename(owner, delete(sentText(member)))).isEqualTo("DeleteChatMessageResponse");
        assertThat(typename(admin, delete(sentText(owner)))).isEqualTo("DeleteChatMessageResponse");
    }

    @Test
    void deletingInADirectChat_isForTheAuthorOnly_whoeverStartedIt() {
        String ofTheStarter = sentText(owner, direct);
        String ofTheOther = sentText(member, direct);

        assertRefused(
                new Refusal("the one who started the chat", owner, delete(ofTheOther)),
                new Refusal("the other one", member, delete(ofTheStarter)));

        assertThat(typename(owner, delete(ofTheStarter))).isEqualTo("DeleteChatMessageResponse");
        assertThat(typename(member, delete(ofTheOther))).isEqualTo("DeleteChatMessageResponse");
    }

    @Test
    void deletingAMessageThatDoesNotExist_isRefused() {
        assertRefused(
                new Refusal("no such message", member, delete(NO_SUCH_ID)),
                new Refusal("a line of the app", owner, delete(systemLine())));
    }

    private static void assertRefused(Refusal... refusals) {
        assertSoftly(softly -> {
            for (Refusal refusal : refusals) {
                softly.assertThatCode(() -> assertThat(typename(refusal.caller(), refusal.call()))
                                .isEqualTo("RefusedError"))
                        .as(refusal.why())
                        .doesNotThrowAnyException();
            }
        });
    }

    private static Map<String, Object> readChat(HttpGraphQlTester reader, String chat) {
        Map<String, Object> answer = new HashMap<>(reader.document("query($id: ID!) { chatRoom(id: $id) { id } }")
                .variable("id", chat)
                .execute()
                .returnResponse()
                .toMap());
        answer.computeIfPresent(
                "errors",
                (_, errors) -> ((List<?>) errors)
                        .stream()
                                .map(ChatRefusalsIntegrationTest::withoutReference)
                                .toList());
        return answer;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> withoutReference(Object error) {
        Map<String, Object> fields = new HashMap<>((Map<String, Object>) error);
        fields.computeIfPresent(
                "extensions", (_, extensions) -> extensionsWithoutReference((Map<String, Object>) extensions));
        return fields;
    }

    private String leagueRoom() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String league = leagues.createLeague(leagues.createOrganization("Refusals Org"), "Refusals League", "PUBLIC");
        return roomOf(league);
    }

    private String casualGroupRoom() {
        return roomOf(new GroupTestFixtures(owner.tester()).createGroup("Refusals Group"));
    }

    private String roomOf(String communityId) {
        awaitEventPublicationsDrained();
        return jdbcTemplate.queryForObject(
                "select id from chat_room where community_id = ?", String.class, Long.valueOf(communityId));
    }

    private String sentText(Account sender) {
        return sentText(sender, group);
    }

    private static String sentText(Account sender, String room) {
        Map<String, Object> sent =
                mutation(sender, send(room), "... on SendChatMessageResponse { chatMessage { id } }");
        return (String) ((Map<?, ?>) sent.get("chatMessage")).get("id");
    }

    private String systemLine() {
        followEachOther(owner, newcomer);
        assertThat(typename(owner, add(group, newcomer))).isEqualTo("AddChatRoomMembersResponse");
        return jdbcTemplate.queryForObject(
                "select id from chat_message where room_id = ? and message_type = 'SYSTEM'",
                String.class,
                Long.valueOf(group));
    }

    private Map<Long, String> rolesIn(String room) {
        return jdbcTemplate
                .queryForList("select user_id, role from chat_room_member where chat_room_id = ?", Long.valueOf(room))
                .stream()
                .collect(Collectors.toMap(row -> (Long) row.get("user_id"), row -> (String) row.get("role")));
    }

    private String createdRoom(String call, String response) {
        Map<String, Object> created = mutation(owner, call, "... on %s { chatRoom { id } }".formatted(response));
        return (String) ((Map<?, ?>) created.get("chatRoom")).get("id");
    }

    private static String typename(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    private static String add(String room, Account person) {
        return "addChatRoomMembers(input: { chatRoomId: %s, userIds: [%s] })".formatted(room, person.id());
    }

    private static String remove(String room, Account person) {
        return "removeChatRoomMember(input: { chatRoomId: %s, userId: %s })".formatted(room, person.id());
    }

    private static String changeRole(String room, Account person, String role) {
        return "updateChatRoomMemberRole(input: { chatRoomId: %s, userId: %s, role: %s })"
                .formatted(room, person.id(), role);
    }

    private static String leave(String room) {
        return "leaveChatRoom(input: { chatRoomId: %s })".formatted(room);
    }

    private static String rename(String room) {
        return "renameChatRoom(input: { chatRoomId: %s, name: \"Weekday\" })".formatted(room);
    }

    private static String send(String room) {
        return reply(room, null);
    }

    private static String reply(String room, String message) {
        return "sendChatMessage(input: { textMessage: { requestId: \"%s\", chatRoomId: %s, content: \"Hi\", replyToId: %s } })"
                .formatted(UUID.randomUUID(), room, message);
    }

    private static String edit(String message) {
        return "updateChatMessage(input: { textMessage: { id: %s, content: \"Hello\" } })".formatted(message);
    }

    private static String delete(String message) {
        return "deleteChatMessage(input: { id: %s })".formatted(message);
    }
}
