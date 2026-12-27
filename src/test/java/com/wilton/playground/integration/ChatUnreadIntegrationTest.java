package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatRoomService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

class ChatUnreadIntegrationTest extends AbstractIntegrationTest {

    private static final int ROUNDS = 20;

    private static final String MESSAGE = "id type: __typename createdDate ... on UserChatMessage { updatedDate }";

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ChatRoomService chatRoomService;

    @Autowired
    private ChatRoomRepository chatRoomRepository;

    @Autowired
    private ChatRoomMemberRepository chatRoomMemberRepository;

    private Caller sam;
    private Caller kim;
    private Caller lee;

    @BeforeEach
    void setUp() {
        sam = caller("unread-sam");
        kim = caller("unread-kim");
        lee = caller("unread-lee");
        makeMutualFollows(sam.tester(), sam.id(), kim.tester(), kim.id());
        makeMutualFollows(sam.tester(), sam.id(), lee.tester(), lee.id());
    }

    @Test
    void photoCheckedWhileLaterTextsWereRead_isUnreadLastAndNotEdited() throws Exception {
        Long room = createRoom("Photo");
        Long otherRoom = createRoom("Other");
        UploadTestFixtures uploads = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        uploads.stubPresign();
        uploads.stubObjectPresent();
        String resourceId =
                uploads.requestUpload(sam.tester(), "chatMedia: { chatRoomId: %d }".formatted(room), "image/png");
        CountDownLatch checking = new CountDownLatch(1);
        CountDownLatch checked = new CountDownLatch(1);
        doAnswer(_ -> {
                    checking.countDown();
                    checked.await(10, TimeUnit.SECONDS);
                    return HeadObjectResponse.builder()
                            .contentLength(1024L)
                            .eTag("\"e1\"")
                            .build();
                })
                .when(s3Client)
                .headObject(any(HeadObjectRequest.class));

        Message photo;
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<Message> sending = pool.submit(
                    () -> send(sam, "mediaMessage: { chatRoomId: %d, resourceId: %s }".formatted(room, resourceId)));
            assertThat(checking.await(10, TimeUnit.SECONDS)).isTrue();
            sendText(kim, room);
            sendText(kim, otherRoom);
            assertThat(isRead(kim, room)).isTrue();
            assertThat(chatIds(kim)).containsExactly(otherRoom, room);
            checked.countDown();
            photo = sending.get(10, TimeUnit.SECONDS);
        }

        assertThat(photo.updatedDate()).isNull();
        assertThat(messages(kim, room)).last().isEqualTo(photo);
        assertThat(chat(kim, room)).isEqualTo(new Chat(room, false, photo.createdDate()));
        assertThat(chatIds(kim)).containsExactly(room, otherRoom);
    }

    @Test
    void sending_doesNotMarkAnUnseenMessage() {
        Long room = createRoom("Unseen");
        sendText(sam, room);

        sendText(kim, room);

        assertThat(isRead(kim, room)).isFalse();
        assertThat(isRead(sam, room)).isFalse();
    }

    @Test
    void sending_whenEverythingWasRead_leavesNoDot() {
        Long room = createRoom("Seen");
        readUpTo(kim, room, sendText(sam, room));

        sendText(kim, room);

        assertThat(isRead(kim, room)).isTrue();
        assertThat(isRead(sam, room)).isFalse();
    }

    @Test
    void twoSendersAtOnce_bothAreSent_withDifferentDates() throws Exception {
        Long room = createRoom("Both");

        for (int round = 0; round < ROUNDS; round++) {
            try (GameRowLockGate gate = holdingRoom(room)) {
                gate.runInQueueOrder(
                        () -> sendText(sam, room).id(),
                        () -> sendText(kim, room).id());
            }
        }

        List<Message> messages = messages(sam, room);
        assertThat(messages).hasSize(2 * ROUNDS);
        assertDatesRise(messages);
    }

    @Test
    void textWaitingBehindAJoin_isDatedAfterTheLine_andIsUnread() throws Exception {
        Long room = createRoom("Join");

        Message text = sendTextBehind(
                sam, room, () -> chatRoomService.addChatRoomMember(room, lee.id(), ArchiveRaceSupport.principal(sam)));

        List<Message> messages = messages(kim, room);
        Message line = messages.getFirst();
        assertThat(line.type()).isEqualTo("MemberJoinedChatMessage");
        assertThat(messages).containsExactly(line, text);
        assertDatesRise(messages);
        readUpTo(kim, room, line);
        assertThat(isRead(kim, room)).isFalse();
    }

    @Test
    void whenTheClockWentBackAfterALine_theNextMessagesAreStillDatedAfterIt() {
        Long room = createRoom("Clock");
        addMember(room, lee);
        jdbcTemplate.update(
                "UPDATE chat_message SET created_date = created_date + interval '1 minute' WHERE room_id = ?", room);

        sendText(sam, room);
        removeMember(room, lee);

        List<Message> messages = messages(sam, room);
        assertThat(messages)
                .extracting(Message::type)
                .containsExactly("MemberJoinedChatMessage", "TextChatMessage", "MemberLeftChatMessage");
        assertDatesRise(messages);
    }

    @Test
    void removedWhileSending_theMessageIsSent() throws Exception {
        Long room = createRoom("Removed");

        Message text = sendTextBehind(
                kim,
                room,
                () -> chatRoomService.removeChatRoomMember(room, kim.id(), ArchiveRaceSupport.principal(sam)));

        List<Message> messages = messages(sam, room);
        assertThat(messages).extracting(Message::type).containsExactly("MemberLeftChatMessage", "TextChatMessage");
        assertThat(messages).last().isEqualTo(text);
        assertDatesRise(messages);
    }

    @Test
    void sendingAndBeingRemovedAtOnce_doNotDeadlock() throws Exception {
        Long room = createRoom("Both ways");
        String sendText =
                "sendChatMessage(input: { textMessage: { chatRoomId: %d, content: \"Hi\" } })".formatted(room);

        for (int round = 0; round < 5; round++) {
            assertThat(inQueueOrder(room, kim, sendText, sam, removal(room, kim)))
                    .containsExactly("SendChatMessageResponse", "RemoveChatRoomMemberResponse");
            addMember(room, kim);
        }

        assertDatesRise(messages(sam, room));
    }

    @Test
    void addedTwiceAtOnce_isAddedOnce() throws Exception {
        Long room = createRoom("Twice");

        assertThat(inQueueOrder(room, sam, addition(room, lee), sam, addition(room, lee)))
                .containsExactly("AddChatRoomMemberResponse", "AddChatRoomMemberResponse");

        assertThat(messages(sam, room)).extracting(Message::type).containsExactly("MemberJoinedChatMessage");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void leavingWhileBeingRemoved_isOneDeparture(boolean leavesFirst) throws Exception {
        Long room = createRoom("Gone");
        String leave = "leaveChatRoom(input: { chatRoomId: %d })".formatted(room);

        List<String> answers = leavesFirst
                ? inQueueOrder(room, kim, leave, sam, removal(room, kim))
                : inQueueOrder(room, sam, removal(room, kim), kim, leave);

        assertThat(answers)
                .containsExactly(
                        leavesFirst ? "LeaveChatRoomResponse" : "RemoveChatRoomMemberResponse", "UserNotFoundError");
        assertThat(messages(sam, room)).extracting(Message::type).containsExactly("MemberLeftChatMessage");
    }

    @Test
    void leavingALeague_waitsForItsTurnInTheRoom() throws Exception {
        LeagueTestFixtures leagues = new LeagueTestFixtures(sam.tester());
        String league = leagues.createLeague(leagues.createOrganization("Unread Org"), "Unread League", "PUBLIC");
        leagues.addMember(league, kim.tester(), kim.id());
        awaitEventPublicationsDrained();
        Long room = jdbcTemplate.queryForObject(
                "SELECT chat_room_id FROM league WHERE id = ?", Long.class, Long.valueOf(league));

        String answer = ArchiveRaceSupport.waiterBehind(
                transactionManager,
                jdbcTemplate,
                "Chat room " + room,
                () -> lockRoom(room),
                "from chat_room where id = $1 for no key update",
                () -> ArchiveRaceSupport.typename(kim, "leaveLeague(leagueId: %s)".formatted(league)));

        assertThat(answer).isEqualTo("LeaveLeagueResponse");
        assertThat(messages(sam, room)).last().extracting(Message::type).isEqualTo("MemberLeftChatMessage");
        assertDatesRise(messages(sam, room));
    }

    @Test
    void textWaitingWhileTheRoomIsClosed_isRefused() throws Exception {
        LeagueTestFixtures leagues = new LeagueTestFixtures(sam.tester());
        String league = leagues.createLeague(leagues.createOrganization("Closed Org"), "Closed League", "PUBLIC");
        awaitEventPublicationsDrained();
        Long room = jdbcTemplate.queryForObject(
                "SELECT chat_room_id FROM league WHERE id = ?", Long.class, Long.valueOf(league));
        String sendText =
                "sendChatMessage(input: { textMessage: { chatRoomId: %d, content: \"Hi\" } })".formatted(room);

        String answer = answerBehind(
                room, () -> ArchiveRaceSupport.typename(sam, sendText), () -> chatRoomService.markReadOnly(room));

        assertThat(answer).isEqualTo("ChatRoomReadOnlyError");
        assertThat(messages(sam, room)).isEmpty();
    }

    @Test
    void promotedWhileTheirRemovalWaits_stays() throws Exception {
        Long room = createRoom("Promoted");
        addMember(room, lee);
        changeRole(room, kim, ChatRoomRole.ADMIN);

        String answer = answerBehind(
                room,
                () -> ArchiveRaceSupport.typename(kim, removal(room, lee)),
                () -> changeRole(room, lee, ChatRoomRole.ADMIN));

        assertThat(answer).isEqualTo("InsufficientRoleError");
        assertThat(chatRoomMemberRepository.existsByChatRoom_IdAndUser_Id(room, lee.id()))
                .isTrue();
    }

    @Test
    void madeOwnerWhileLeaving_stays() throws Exception {
        Long room = createRoom("Owner");

        String answer = answerBehind(
                room,
                () -> ArchiveRaceSupport.typename(kim, "leaveChatRoom(input: { chatRoomId: %d })".formatted(room)),
                () -> changeRole(room, kim, ChatRoomRole.OWNER));

        assertThat(answer).isEqualTo("OwnerCannotLeaveError");
        assertThat(chatRoomMemberRepository.existsByChatRoom_IdAndUser_Id(room, kim.id()))
                .isTrue();
    }

    @Test
    void renameAndRoleChange_keepBothDates() {
        Long room = createRoom("Before");
        Long laterRoom = createRoom("Later");

        Message text = new TransactionTemplate(transactionManager).execute(_ -> {
            chatRoomRepository.findById(room).orElseThrow();
            chatRoomMemberRepository.findByChatRoom_IdAndUser_Id(room, kim.id()).orElseThrow();
            Message sentMeanwhile = sendText(kim, room);
            sendText(kim, laterRoom);
            chatRoomService.renameChatRoom(room, "After", ArchiveRaceSupport.principal(sam));
            changeRole(room, kim, ChatRoomRole.ADMIN);
            return sentMeanwhile;
        });

        assertThat(chat(kim, room)).isEqualTo(new Chat(room, true, text.createdDate()));
        assertThat(isRead(sam, room)).isFalse();
        assertThat(chatIds(kim)).containsExactly(laterRoom, room);
    }

    @Test
    void editingAndDeleting_doNotMoveTheChat() {
        Long room = createRoom("Edited");
        Long laterRoom = createRoom("Later");
        Message text = sendText(sam, room);
        readUpTo(kim, room, text);
        sendText(sam, laterRoom);

        assertThat(ArchiveRaceSupport.typename(
                        sam,
                        "updateChatMessage(input: { textMessage: { id: %s, content: \"Edited\" } })"
                                .formatted(text.id())))
                .isEqualTo("UpdateChatMessageResponse");
        assertThat(chatIds(kim)).containsExactly(laterRoom, room);
        assertThat(isRead(kim, room)).isTrue();

        assertThat(ArchiveRaceSupport.typename(sam, "deleteChatMessage(input: { id: %s })".formatted(text.id())))
                .isEqualTo("DeleteChatMessageResponse");
        assertThat(chatIds(kim)).containsExactly(laterRoom, room);
        assertThat(chat(kim, room)).isEqualTo(new Chat(room, true, text.createdDate()));
    }

    @Test
    void joiningAndLeaving_makeNoDot_andDoNotMoveTheChat() {
        Long room = createRoom("Lines");
        Long laterRoom = createRoom("Later");
        Message text = sendText(sam, room);
        readUpTo(kim, room, text);
        sendText(sam, laterRoom);

        addMember(room, lee);
        removeMember(room, lee);

        assertThat(messages(kim, room))
                .hasSize(3)
                .allSatisfy(message -> assertThat(message.updatedDate()).isNull());
        assertThat(chat(kim, room)).isEqualTo(new Chat(room, true, text.createdDate()));
        assertThat(chatIds(kim)).containsExactly(laterRoom, room);
    }

    @Test
    void addedToARoomWithMessages_isUnread_emptyRoomIsNot() {
        Long emptyRoom = createRoom("Empty");
        Long room = createRoom("Written in");
        Message text = sendText(sam, room);

        addMember(emptyRoom, lee);
        addMember(room, lee);
        assertThat(isRead(lee, emptyRoom)).isTrue();
        assertThat(isRead(lee, room)).isFalse();

        readUpTo(lee, room, text);
        assertThat(isRead(lee, room)).isTrue();
        removeMember(room, lee);
        assertThat(chatRoomService.findUnreadRoomIds(Set.of(room), lee.id()))
                .as("unread for somebody who is not in the room")
                .isEmpty();
        addMember(room, lee);
        assertThat(isRead(lee, room)).isFalse();
    }

    @Test
    void isRead_ofSeveralRooms_isOneStatement() {
        sendText(sam, createRoom("One"));
        long ofOneRoom = StatementCounter.preparedStatements(() -> chats(kim)).count();
        createRoom("Two");
        sendText(sam, createRoom("Three"));

        StatementCounter.Statements ofThreeRooms =
                StatementCounter.preparedStatements(() -> assertThat(chats(kim)).hasSize(3));

        assertThat(ofThreeRooms.count()).as(ofThreeRooms.toString()).isEqualTo(ofOneRoom);
    }

    private Caller caller(String sub) {
        var tester = authenticatedTester(sub);
        return new Caller(tester, getCurrentUserId(tester), sub);
    }

    private Long createRoom(String name) {
        return sam.tester()
                .document("""
                        mutation { createGroupChat(input: { name: "%s", userIds: [%d] }) {
                          ... on CreateGroupChatResponse { chatRoom { id } }
                        } }
                        """.formatted(name, kim.id()))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(Long.class)
                .get();
    }

    private static Message sendText(Caller sender, Long room) {
        return send(sender, "textMessage: { chatRoomId: %d, content: \"Hi\" }".formatted(room));
    }

    private Message sendTextBehind(Caller sender, Long room, Runnable changeWhileTheTextWaits) throws Exception {
        return answerBehind(room, () -> sendText(sender, room), changeWhileTheTextWaits);
    }

    private <T> T answerBehind(Long room, Callable<T> call, Runnable changeWhileItWaits) throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<T> waiting = new TransactionTemplate(transactionManager).execute(_ -> {
                lockRoom(room);
                Future<T> answer = pool.submit(call);
                awaitSomebodyBehindThisTransaction();
                changeWhileItWaits.run();
                return answer;
            });
            return waiting.get(10, TimeUnit.SECONDS);
        }
    }

    private static Message send(Caller sender, String input) {
        return sender.tester()
                .document("""
                        mutation { sendChatMessage(input: { %s }) {
                          ... on SendChatMessageResponse { chatMessage { %s } }
                        } }
                        """.formatted(input, MESSAGE))
                .execute()
                .path("sendChatMessage.chatMessage")
                .entity(Message.class)
                .get();
    }

    private static String addition(Long room, Caller member) {
        return "addChatRoomMember(input: { chatRoomId: %d, userId: %d })".formatted(room, member.id());
    }

    private static String removal(Long room, Caller member) {
        return "removeChatRoomMember(input: { chatRoomId: %d, userId: %d })".formatted(room, member.id());
    }

    private void addMember(Long room, Caller member) {
        assertThat(ArchiveRaceSupport.typename(sam, addition(room, member))).isEqualTo("AddChatRoomMemberResponse");
    }

    private void removeMember(Long room, Caller member) {
        assertThat(ArchiveRaceSupport.typename(sam, removal(room, member))).isEqualTo("RemoveChatRoomMemberResponse");
    }

    private void changeRole(Long room, Caller member, ChatRoomRole role) {
        chatRoomService.updateChatRoomMemberRole(room, member.id(), role, ArchiveRaceSupport.principal(sam));
    }

    private void readUpTo(Caller reader, Long room, Message message) {
        jdbcTemplate.update(
                "UPDATE chat_room_member SET read_date = (SELECT created_date FROM chat_message WHERE id = ?)"
                        + " WHERE chat_room_id = ? AND user_id = ?",
                Long.valueOf(message.id()),
                room,
                reader.id());
    }

    private static List<Chat> chats(Caller viewer) {
        return viewer.tester()
                .document("query { chatRooms(first: 10) { edges { node { id isRead lastMessageDate } } } }")
                .execute()
                .path("chatRooms.edges[*].node")
                .entityList(Chat.class)
                .get();
    }

    private static List<Long> chatIds(Caller viewer) {
        return chats(viewer).stream().map(Chat::id).toList();
    }

    private static Chat chat(Caller viewer, Long room) {
        return chats(viewer).stream()
                .filter(chat -> chat.id().equals(room))
                .findFirst()
                .orElseThrow();
    }

    private static boolean isRead(Caller viewer, Long room) {
        return chat(viewer, room).isRead();
    }

    private static List<Message> messages(Caller viewer, Long room) {
        return viewer.tester()
                .document("query { chatRoom(id: %d) { chatMessages(last: 50) { edges { node { %s } } } } }"
                        .formatted(room, MESSAGE))
                .execute()
                .path("chatRoom.chatMessages.edges[*].node")
                .entityList(Message.class)
                .get();
    }

    private static void assertDatesRise(List<Message> messages) {
        for (int i = 1; i < messages.size(); i++) {
            assertThat(messages.get(i).createdDate())
                    .as("a millisecond after the message before it")
                    .isAfterOrEqualTo(messages.get(i - 1).createdDate().plusMillis(1));
        }
    }

    private List<String> inQueueOrder(Long room, Caller first, String firstCall, Caller second, String secondCall)
            throws Exception {
        try (GameRowLockGate gate = holdingRoom(room)) {
            return gate.runInQueueOrder(
                    () -> ArchiveRaceSupport.typename(first, firstCall),
                    () -> ArchiveRaceSupport.typename(second, secondCall));
        }
    }

    private GameRowLockGate holdingRoom(Long room) {
        return GameRowLockGate.holding(transactionManager, jdbcTemplate, "Chat room " + room, () -> lockRoom(room));
    }

    private void lockRoom(Long room) {
        jdbcTemplate.queryForObject("SELECT id FROM chat_room WHERE id = ? FOR NO KEY UPDATE", Long.class, room);
    }

    private void awaitSomebodyBehindThisTransaction() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInSameThread()
                .pollInterval(Duration.ofMillis(20))
                .until(() -> jdbcTemplate.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM pg_locks"
                                + " WHERE NOT granted AND pg_backend_pid() = ANY (pg_blocking_pids(pid)))",
                        Boolean.class));
    }

    @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
    private record Chat(Long id, boolean isRead, Instant lastMessageDate) {}

    @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
    private record Message(String id, String type, Instant createdDate, Instant updatedDate) {}
}
