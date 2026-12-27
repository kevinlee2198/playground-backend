package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.graphql.GraphQlResponse;
import org.springframework.graphql.execution.ErrorType;

class ChatLimitsIntegrationTest extends AbstractFollowIntegrationTest {

    private static final long NO_SUCH_ID = 9_000_000_000L;

    private Account owner;
    private Account friend;
    private String chat;
    private String message;

    private enum Limit {
        NAME_OF_A_NEW_CHAT(100, "CreateGroupChatResponse"),
        NEW_NAME(100, "RenameChatRoomResponse"),
        MESSAGE(5000, "SendChatMessageResponse"),
        EDITED_MESSAGE(5000, "UpdateChatMessageResponse"),
        CAPTION_OF_AN_UPLOAD_THAT_IS_NOT_THERE(5000, "RefusedError"),
        PEOPLE_FOR_A_NEW_CHAT_WHO_DO_NOT_EXIST(100, "RefusedError"),
        PEOPLE_TO_ADD_WHO_DO_NOT_EXIST(100, "RefusedError");

        private final int most;
        private final String answerAtTheLimit;

        Limit(int most, String answerAtTheLimit) {
            this.most = most;
            this.answerAtTheLimit = answerAtTheLimit;
        }
    }

    @BeforeEach
    void aGroupChatWithAMessage() {
        owner = account("cli-owner");
        friend = account("cli-friend");
        makeMutualFollows(owner.tester(), owner.id(), friend.tester(), friend.id());
        chat = idOf(createGroupChat("Weekend", List.of(friend.id())), "CreateGroupChatResponse", "chatRoom");
        message = idOf(send("Hi"), "SendChatMessageResponse", "chatMessage");
    }

    @ParameterizedTest
    @EnumSource(Limit.class)
    void upToTheLimit_isAnswered_andOneMoreIsABadRequest_whichChangesNothing(Limit limit) {
        assertThat(mutation(owner, call(limit, limit.most), "").get("__typename"))
                .isEqualTo(limit.answerAtTheLimit);
        List<Map<String, Object>> before = everythingStored();

        GraphQlResponse answer = owner.tester()
                .document("mutation { " + call(limit, limit.most + 1) + " { __typename } }")
                .execute()
                .returnResponse();

        assertThat(answer.getErrors()).hasSize(1);
        assertThat(answer.getErrors().getFirst().getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
        assertThat(everythingStored()).isEqualTo(before);
    }

    private String call(Limit limit, int size) {
        String text = "a".repeat(size);
        List<Long> people =
                LongStream.range(NO_SUCH_ID, NO_SUCH_ID + size).boxed().toList();
        return switch (limit) {
            case NAME_OF_A_NEW_CHAT -> createGroupChat(text, List.of(friend.id()));
            case NEW_NAME -> "renameChatRoom(input: { chatRoomId: %s, name: \"%s\" })".formatted(chat, text);
            case MESSAGE -> send(text);
            case EDITED_MESSAGE ->
                "updateChatMessage(input: { textMessage: { id: %s, content: \"%s\" } })".formatted(message, text);
            case CAPTION_OF_AN_UPLOAD_THAT_IS_NOT_THERE ->
                "sendChatMessage(input: { mediaMessage: { requestId: \"%s\", chatRoomId: %s, resourceId: %d, caption: \"%s\" } })"
                        .formatted(UUID.randomUUID(), chat, NO_SUCH_ID, text);
            case PEOPLE_FOR_A_NEW_CHAT_WHO_DO_NOT_EXIST -> createGroupChat("Many", people);
            case PEOPLE_TO_ADD_WHO_DO_NOT_EXIST ->
                "addChatRoomMembers(input: { chatRoomId: %s, userIds: %s })".formatted(chat, people);
        };
    }

    private static String createGroupChat(String name, List<Long> people) {
        return "createGroupChat(input: { requestId: \"%s\", name: \"%s\", userIds: %s })"
                .formatted(UUID.randomUUID(), name, people);
    }

    private String send(String text) {
        return "sendChatMessage(input: { textMessage: { requestId: \"%s\", chatRoomId: %s, content: \"%s\" } })"
                .formatted(UUID.randomUUID(), chat, text);
    }

    private String idOf(String call, String response, String field) {
        Map<String, Object> created = mutation(owner, call, "... on %s { %s { id } }".formatted(response, field));
        return (String) ((Map<?, ?>) created.get(field)).get("id");
    }

    private List<Map<String, Object>> everythingStored() {
        return jdbcTemplate.queryForList("select id, name as text from chat_room"
                + " union all select id, content from chat_message union all select id, role from chat_room_member"
                + " order by id, text");
    }
}
