package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatementCounter.preparedStatements;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;

class ChatAcrossABlockIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String ROOMS = """
            query { chatRooms(first: 10) { edges { node {
              id
              ... on GroupChatRoom { name }
              members(first: 10) { edges { node { user { id username displayName } } } }
            } } } }
            """;

    private static final String MESSAGES = """
            query { chatRoom(id: %s) { chatMessages(last: 10) { edges { node {
              ... on TextChatMessage {
                content
                user { id username displayName }
                replyTo { ... on TextChatMessage { content user { id } } }
              }
            } } } } }
            """;

    private Account viewer;
    private Account other;
    private String roomId;

    @BeforeEach
    void aRoomSharedByTwoPeople() {
        viewer = account("cab-viewer");
        other = account("cab-other");
        makeMutualFollows(viewer.tester(), viewer.id(), other.tester(), other.id());
        roomId = viewer.tester()
                .document("""
                        mutation { createGroupChat(input: { requestId: "%s", name: "Shared", userIds: [%s] }) {
                          ... on CreateGroupChatResponse { chatRoom { id } }
                        } }
                        """.formatted(UUID.randomUUID(), other.id()))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
    }

    @Test
    void theRoomTheNamesTheMessagesAndTheRepliedToMessage_areShown_whoeverBlocked() {
        String messageId = sendText(other, "Question", null);
        sendText(viewer, "Answer", messageId);

        block(viewer, other);

        assertEverythingIsShownTo(viewer);
        assertEverythingIsShownTo(other);
    }

    @Test
    void anExistingDirectChat_opensAcrossABlock_andCannotBeWrittenIn() {
        roomId = openDirectChat(viewer, other);
        String messageId = sendText(other, "Before", null);

        block(viewer, other);

        assertThat(mutationTypename(
                        other,
                        "updateChatMessage(input: { textMessage: { id: %s, content: \"After\" } })"
                                .formatted(messageId)))
                .isEqualTo("RefusedError");
        assertThat(openDirectChat(viewer, other)).isEqualTo(roomId);
        assertThat(openDirectChat(other, viewer)).isEqualTo(roomId);
        for (Account reader : List.of(viewer, other)) {
            rooms(reader)
                    .path("chatRooms.edges[*].node.id")
                    .entityList(String.class)
                    .contains(roomId);
            messages(reader)
                    .path("chatRoom.chatMessages.edges[*].node.content")
                    .entityList(String.class)
                    .containsExactly("Before");
            assertThat(mutationTypename(
                            reader,
                            "sendChatMessage(input: { textMessage: { requestId: \"%s\", chatRoomId: %s, content: \"After\" } })"
                                    .formatted(UUID.randomUUID(), roomId)))
                    .isEqualTo("RefusedError");
        }
    }

    @Test
    void theRoomList_isReadWithoutTheBlocks() {
        block(viewer, other);

        assertNoReadOfBlocks(preparedStatements(() -> rooms(viewer)));
    }

    @Test
    void repliedToMessages_areReadWithoutTheBlocks() {
        String messageId = sendText(other, "Question", null);
        sendText(viewer, "Answer", messageId);
        block(viewer, other);

        assertNoReadOfBlocks(preparedStatements(() -> messages(viewer)));
    }

    private void assertEverythingIsShownTo(Account reader) {
        rooms(reader)
                .path("chatRooms.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(roomId)
                .path("chatRooms.edges[0].node.name")
                .entity(String.class)
                .isEqualTo("Shared")
                .path("chatRooms.edges[0].node.members.edges[*].node.user.username")
                .entityList(String.class)
                .containsExactly("cab-viewer", "cab-other");
        messages(reader)
                .path("chatRoom.chatMessages.edges[*].node.content")
                .entityList(String.class)
                .containsExactly("Question", "Answer")
                .path("chatRoom.chatMessages.edges[*].node.user.username")
                .entityList(String.class)
                .containsExactly("cab-other", "cab-viewer")
                .path("chatRoom.chatMessages.edges[1].node.replyTo.content")
                .entity(String.class)
                .isEqualTo("Question")
                .path("chatRoom.chatMessages.edges[1].node.replyTo.user.id")
                .entity(Long.class)
                .isEqualTo(other.id());
    }

    private static void assertNoReadOfBlocks(Statements statements) {
        assertThat(statements.statements())
                .isNotEmpty()
                .noneMatch(statement -> statement.sql().contains("user_block"));
    }

    private static GraphQlTester.Response rooms(Account reader) {
        return reader.tester().document(ROOMS).execute();
    }

    private GraphQlTester.Response messages(Account reader) {
        return reader.tester().document(MESSAGES.formatted(roomId)).execute();
    }

    private static String openDirectChat(Account opener, Account person) {
        return opener.tester()
                .document("""
                        mutation { createDirectMessage(input: { userId: %s }) {
                          ... on CreateDirectMessageResponse { chatRoom { id } }
                        } }
                        """.formatted(person.id()))
                .execute()
                .path("createDirectMessage.chatRoom.id")
                .entity(String.class)
                .get();
    }

    private String sendText(Account sender, String content, String replyToId) {
        return sender.tester()
                .document("""
                        mutation {
                          sendChatMessage(input: {
                            textMessage: { requestId: "%s", chatRoomId: %s, content: "%s", replyToId: %s }
                          }) { ... on SendChatMessageResponse { chatMessage { id } } }
                        }
                        """.formatted(UUID.randomUUID(), roomId, content, replyToId))
                .execute()
                .path("sendChatMessage.chatMessage.id")
                .entity(String.class)
                .get();
    }
}
