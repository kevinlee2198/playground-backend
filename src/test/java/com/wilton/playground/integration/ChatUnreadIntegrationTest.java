package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.SendTextChatMessageRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.Disposable;
import reactor.core.Disposables;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

class ChatUnreadIntegrationTest extends AbstractIntegrationTest {

    private static final int ROUNDS = 20;

    private static final String MESSAGE = "id type: __typename createdDate ... on UserChatMessage { updatedDate }";

    private static final String CHAT_EVENTS = """
            subscription {
              chatEvents {
                type: __typename
                unreadChatRoomCount
                ... on ChatRoomEvent { chatRoom { id isRead } }
                ... on ChatMessageEvent { chatMessage { ... on TextChatMessage { content } } }
              }
            }
            """;

    private static final Long NOWHERE = 999_999_999L;

    private final Disposable.Composite subscriptions = Disposables.composite();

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
    private ChatMessageService chatMessageService;

    @Autowired
    private MembershipService membershipService;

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

    @AfterEach
    void disposeSubscriptions() {
        subscriptions.dispose();
    }

    @Test
    void photoCheckedWhileLaterTextsWereRead_isUnreadLastAndNotEdited() throws Exception {
        Long room = createRoom("Photo");
        Long otherRoom = createRoom("Other");

        Message photo = sendPhotoCheckedWhile(room, () -> {
            sendText(kim, room);
            dateHalfAMillisecondAfter(room, otherRoom);
            assertThat(isRead(kim, room)).isTrue();
            assertThat(chatIds(kim)).containsExactly(otherRoom, room);
        });

        assertThat(photo.updatedDate()).isNull();
        assertThat(messages(kim, room)).last().isEqualTo(photo);
        assertThat(chat(kim, room)).isEqualTo(new Chat(room, false, photo.createdDate()));
        assertThat(chatIds(kim)).containsExactly(room, otherRoom);
    }

    @Test
    void readingAPhotoThatWasDatedLate_clearsItsDot() throws Exception {
        Long room = createRoom("Late photo");
        Message photo = sendPhotoCheckedWhile(room, () -> readUpTo(kim, room, sendText(sam, room)));
        assertThat(isRead(kim, room)).isFalse();

        readUpTo(kim, room, photo);

        assertThat(isRead(kim, room)).isTrue();
    }

    @Test
    void reading_tellsTheReadersOtherDevice_andNobodyElse() {
        Long room = createRoom("Read");
        Long otherRoom = createRoom("Other");
        Message text = sendText(sam, room);
        Message textInOther = sendText(sam, otherRoom);
        Device phone = connect(kim);
        Device laptop = connect(kim);
        Device samsPhone = connect(sam);
        awaitListening(phone, laptop, samsPhone);

        readUpTo(kim, room, text);
        assertThat(List.of(phone.next(), laptop.next()))
                .containsOnly(new Event("ChatRoomReadEvent", 1, new Room(room, true), null));
        readUpTo(kim, otherRoom, textInOther);
        assertThat(List.of(phone.next(), laptop.next()))
                .containsOnly(new Event("ChatRoomReadEvent", 0, new Room(otherRoom, true), null));
        edit(text, "After the reading");
        assertThat(samsPhone.next().chatMessage()).isEqualTo(new Text("After the reading"));
    }

    @Test
    void theFirstEvent_carriesTheNumber() {
        sendText(sam, createRoom("One"));
        Long secondRoom = createRoom("Two");
        sendText(sam, secondRoom);
        sendText(sam, secondRoom);

        assertThat(connect(kim).next()).isEqualTo(new Event("ChatEventsStartedEvent", 2, null, null));
        assertThat(connect(sam).next()).isEqualTo(new Event("ChatEventsStartedEvent", 0, null, null));
    }

    @Test
    void readingBackwards_andTwice_changeNothing_andSendNoEvent() {
        Long room = createRoom("Backwards");
        Message first = sendText(sam, room);
        Message second = sendText(sam, room);
        readUpTo(kim, room, second);
        Device phone = connect(kim);
        awaitListening(phone);

        readUpTo(kim, room, first);
        readUpTo(kim, room, second);
        edit(second, "After the reading");

        assertThat(phone.next())
                .isEqualTo(
                        new Event("ChatMessageUpdatedEvent", 0, new Room(room, true), new Text("After the reading")));
    }

    @Test
    void twoDevicesReadingAtOnce_theOneThatReadFurtherCounts() throws Exception {
        Long room = createRoom("Two devices");
        Message first = sendText(sam, room);
        Message second = sendText(sam, room);

        String answer = answerBehind(
                () -> chatRoomService.readChatRoom(room, Long.valueOf(second.id()), ArchiveRaceSupport.principal(kim)),
                () -> ArchiveRaceSupport.typename(kim, reading(room, first.id())),
                () -> {});

        assertThat(answer).isEqualTo("ReadChatRoomResponse");
        assertThat(isRead(kim, room)).isTrue();
    }

    @Test
    void aMessageThatArrivesAfterTheOneShown_staysUnread() {
        Long room = createRoom("Shown");
        Message shown = sendText(sam, room);
        Message later = sendText(sam, room);

        readUpTo(kim, room, shown);
        assertThat(isRead(kim, room)).isFalse();

        readUpTo(kim, room, later);
        assertThat(isRead(kim, room)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aMessageThatArrivesDuringTheReading_staysUnread_andNeitherWaits(boolean theMessageBeginsFirst) {
        Long room = createRoom("At once");
        Message shown = sendText(sam, room);

        new TransactionTemplate(transactionManager).executeWithoutResult(_ -> {
            if (theMessageBeginsFirst) {
                chatMessageService.sendChatMessage(textRequest(room), ArchiveRaceSupport.principal(sam));
                readUpTo(kim, room, shown);
            } else {
                chatRoomService.readChatRoom(room, Long.valueOf(shown.id()), ArchiveRaceSupport.principal(kim));
                sendText(sam, room);
            }
        });

        assertThat(isRead(kim, room)).isFalse();
        readUpTo(kim, room, messages(kim, room).getLast());
        assertThat(isRead(kim, room)).isTrue();
    }

    @Test
    void notAMember_noSuchRoom_andAMessageOfAnotherRoom_answerAlike() {
        Long room = createRoom("Refused");
        Long otherRoom = createRoom("Other");
        Long formerRoom = createRoom("Former");
        Message text = sendText(sam, room);
        Message textInOther = sendText(sam, otherRoom);
        Message textInFormer = sendText(sam, formerRoom);
        removeMember(formerRoom, kim);

        Answer neverAMember = read(lee, room, text.id());

        assertThat(neverAMember.type()).isEqualTo("RefusedError");
        assertThat(List.of(
                        read(kim, formerRoom, textInFormer.id()),
                        read(kim, NOWHERE, text.id()),
                        read(kim, room, textInOther.id()),
                        read(kim, room, NOWHERE.toString())))
                .containsOnly(neverAMember);
        assertThat(isRead(kim, room)).isFalse();
        assertThat(read(kim, room, text.id()).type()).isEqualTo("ReadChatRoomResponse");
    }

    @Test
    void theNumber_countsChats_notMessages_andNotRoomsThePersonLeft() {
        Long room = createRoom("One");
        Long secondRoom = createRoom("Two");
        Long leftRoom = createRoom("Left");
        Message text = sendText(sam, room);
        readUpTo(kim, room, text);
        Device phone = connect(kim);
        awaitListening(phone);

        sendText(sam, room);
        sendText(sam, room);
        sendText(sam, secondRoom);
        sendText(sam, leftRoom);
        assertThat(ArchiveRaceSupport.typename(kim, "leaveChatRoom(input: { chatRoomId: %d })".formatted(leftRoom)))
                .isEqualTo("LeaveChatRoomResponse");
        edit(text, "After leaving");

        assertThat(phone.next(5)).extracting(Event::type).endsWith("ChatRoomMemberRemovedEvent");
        assertThat(phone.next())
                .isEqualTo(new Event("ChatMessageUpdatedEvent", 2, new Room(room, false), new Text("After leaving")));
    }

    @Test
    void twoChatsReadAtOnce_theLastEventHasTheNumberOfBoth() {
        Long room = createRoom("First");
        Long otherRoom = createRoom("Second");
        Message text = sendText(sam, room);
        Message textInOther = sendText(sam, otherRoom);
        Device phone = connect(kim);
        awaitListening(phone);

        new TransactionTemplate(transactionManager).executeWithoutResult(_ -> {
            chatRoomService.readChatRoom(room, Long.valueOf(text.id()), ArchiveRaceSupport.principal(kim));
            readUpTo(kim, otherRoom, textInOther);
        });

        assertThat(phone.next(2)).last().isEqualTo(new Event("ChatRoomReadEvent", 0, new Room(room, true), null));
    }

    @Test
    void aMessageOfSomebodyInABlock_counts() {
        Long room = createRoom("Blocked");
        Message text = sendText(sam, room);
        readUpTo(kim, room, text);
        Device phone = connect(kim);
        awaitListening(phone);
        assertThat(ArchiveRaceSupport.typename(kim, "blockUser(input: { userId: %d })".formatted(sam.id())))
                .isEqualTo("BlockUserResponse");

        sendText(sam, room);

        assertThat(phone.next()).isEqualTo(new Event("ChatMessageSentEvent", 1, new Room(room, false), new Text("Hi")));
    }

    @Test
    void textEditedTwice_eachEventCarriesTheNumberAndTheDotOfItsMoment() {
        Long room = createRoom("Edited twice");
        Long otherRoom = createRoom("Other");
        Message text = sendText(sam, room);
        readUpTo(kim, room, text);
        Device phone = connect(kim);
        awaitListening(phone);

        edit(text, "At seven");
        assertThat(phone.next())
                .isEqualTo(new Event("ChatMessageUpdatedEvent", 0, new Room(room, true), new Text("At seven")));
        sendText(sam, room);
        sendText(sam, otherRoom);
        phone.next(2);
        edit(text, "At eight");

        assertThat(phone.next())
                .isEqualTo(new Event("ChatMessageUpdatedEvent", 2, new Room(room, false), new Text("At eight")));
    }

    @Test
    void reading_isOneStatement_andOneCountForEachDevice() {
        Long room = createRoom("Cost");
        Message text = sendText(sam, room);
        Device phone = connect(kim);
        Device laptop = connect(kim);
        awaitListening(phone, laptop);

        List<String> reading = statementsOnChats(() -> {
            readUpTo(kim, room, text);
            phone.next();
            laptop.next();
        });
        List<String> readingAgain = statementsOnChats(() -> readUpTo(kim, room, text));

        assertThat(reading)
                .filteredOn(sql -> sql.startsWith("UPDATE chat_room_member"))
                .hasSize(1);
        assertThat(reading).filteredOn(sql -> sql.startsWith("select count(")).hasSize(2);
        assertThat(reading)
                .as("the update, and for each device the number, the room and isRead")
                .hasSize(1 + 2 * 3);
        assertThat(readingAgain).as("the update and one look-up").hasSize(2);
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
    void sending_tellsTheSendersOtherDevice_thatTheChatIsRead() {
        Long room = createRoom("Own");
        Message text = sendText(sam, room);
        readUpTo(kim, room, text);
        Device laptop = connect(kim);
        awaitListening(laptop);

        sendText(kim, room);

        assertThat(laptop.next()).isEqualTo(new Event("ChatMessageSentEvent", 0, new Room(room, true), new Text("Hi")));
    }

    @Test
    void twoSendersAtOnce_bothAreSent_withDifferentDates() throws Exception {
        Long room = createRoom("Both");

        for (int round = 0; round < ROUNDS; round++) {
            try (GameRowLockGate gate = holdingRoom(room)) {
                gate.runBothAtOnceInAnyOrder(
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
                sam,
                room,
                () -> chatRoomService.addChatRoomMembers(room, Set.of(lee.id()), ArchiveRaceSupport.principal(sam)));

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

        for (int round = 0; round < 5; round++) {
            try (GameRowLockGate gate = holdingRoom(room)) {
                assertThat(gate.runBothAtOnceInAnyOrder(
                                () -> ArchiveRaceSupport.typename(kim, sending(room)),
                                () -> ArchiveRaceSupport.typename(sam, removal(room, kim))))
                        .containsExactly("SendChatMessageResponse", "RemoveChatRoomMemberResponse");
            }
            addMember(room, kim);
        }

        assertDatesRise(messages(sam, room));
    }

    @Test
    void addedTwiceAtOnce_isAddedOnce() throws Exception {
        Long room = createRoom("Twice");

        assertThat(inQueueOrder(room, sam, addition(room, lee), sam, addition(room, lee)))
                .containsExactly("AddChatRoomMembersResponse", "AddChatRoomMembersResponse");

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
                        leavesFirst ? "LeaveChatRoomResponse" : "RemoveChatRoomMemberResponse", "RefusedError");
        assertThat(messages(sam, room)).extracting(Message::type).containsExactly("MemberLeftChatMessage");
    }

    @Test
    void leavingALeague_waitsForItsTurnInTheRoom() throws Exception {
        Long league = createLeagueWithKim();
        Long room = roomOfLeague(league);

        String answer = ArchiveRaceSupport.waiterBehind(
                transactionManager,
                jdbcTemplate,
                "Chat room " + room,
                () -> lockRoom(room),
                "from chat_room where id = $1 for no key update",
                () -> ArchiveRaceSupport.typename(kim, MemberTestFixtures.leave("leagueId", league.toString())));

        assertThat(answer).isEqualTo("LeaveCommunityResponse");
        assertThat(messages(sam, room)).last().extracting(Message::type).isEqualTo("MemberLeftChatMessage");
        assertDatesRise(messages(sam, room));
    }

    @Test
    void textSentWhileSomebodyJoinsTheLeague_doesNotWait_andTheLineComesAfterIt() {
        Long league = createLeagueWithKim();
        Long room = roomOfLeague(league);
        readUpTo(kim, room, messages(kim, room).getLast());

        Message text = new TransactionTemplate(transactionManager).execute(_ -> {
            membershipService.join(CommunityKind.LEAGUE, league, lee.id(), MembershipRole.MEMBER, sam.id());
            return sendText(sam, room);
        });

        List<Message> messages = messages(kim, room);
        assertThat(messages)
                .extracting(Message::type)
                .containsExactly("MemberJoinedChatMessage", "TextChatMessage", "MemberJoinedChatMessage");
        assertThat(messages.get(1)).isEqualTo(text);
        assertDatesRise(messages);
        assertThat(isRead(kim, room)).isFalse();
        readUpTo(kim, room, text);
        assertThat(isRead(kim, room)).isTrue();
    }

    @Test
    void joiningTheLeagueWhileATextIsSent_theLineWaitsAndComesAfterIt() throws Exception {
        Long league = createLeagueWithKim();
        Long room = roomOfLeague(league);
        readUpTo(kim, room, messages(kim, room).getLast());
        String join = MemberTestFixtures.accept(
                MemberTestFixtures.invite(sam.tester(), "leagueId", league.toString(), lee.id()));

        String answer = answerBehind(
                () -> chatMessageService.sendChatMessage(textRequest(room), ArchiveRaceSupport.principal(sam)),
                () -> ArchiveRaceSupport.typename(lee, join),
                () -> {});

        assertThat(answer).isEqualTo("AcceptInvitationResponse");
        List<Message> messages = messages(kim, room);
        assertThat(messages)
                .extracting(Message::type)
                .containsExactly("MemberJoinedChatMessage", "TextChatMessage", "MemberJoinedChatMessage");
        assertDatesRise(messages);
        assertThat(isRead(kim, room)).isFalse();
        readUpTo(kim, room, messages.getLast());
        assertThat(isRead(kim, room)).isTrue();
    }

    @Test
    void textWaitingWhileTheRoomIsClosed_isRefused() throws Exception {
        LeagueTestFixtures leagues = new LeagueTestFixtures(sam.tester());
        String league = leagues.createLeague(leagues.createOrganization("Closed Org"), "Closed League", "PUBLIC");
        awaitEventPublicationsDrained();
        Long room = roomOfLeague(Long.valueOf(league));

        String answer = answerBehind(
                room, () -> ArchiveRaceSupport.typename(sam, sending(room)), () -> chatRoomService.markReadOnly(room));

        assertThat(answer).isEqualTo("RefusedError");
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

        assertThat(answer).isEqualTo("RefusedError");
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

        assertThat(answer).isEqualTo("RefusedError");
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
            dateHalfAMillisecondAfter(room, laterRoom);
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
        dateHalfAMillisecondAfter(room, laterRoom);

        edit(text, "Edited");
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
        dateHalfAMillisecondAfter(room, laterRoom);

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
                        mutation { createGroupChat(input: { requestId: "%s", name: "%s", userIds: [%d] }) {
                          ... on CreateGroupChatResponse { chatRoom { id } }
                        } }
                        """.formatted(UUID.randomUUID(), name, kim.id()))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(Long.class)
                .get();
    }

    private Long createLeagueWithKim() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(sam.tester());
        String league = leagues.createLeague(leagues.createOrganization("Unread Org"), "Unread League", "PUBLIC");
        leagues.addMember(league, kim.tester(), kim.id());
        awaitEventPublicationsDrained();
        return Long.valueOf(league);
    }

    private Long roomOfLeague(Long league) {
        return jdbcTemplate.queryForObject("SELECT id FROM chat_room WHERE community_id = ?", Long.class, league);
    }

    private static Message sendText(Caller sender, Long room) {
        return send(sender, textMessage(room));
    }

    private static String sending(Long room) {
        return "sendChatMessage(input: { %s })".formatted(textMessage(room));
    }

    private static String textMessage(Long room) {
        return "textMessage: { requestId: \"%s\", chatRoomId: %d, content: \"Hi\" }".formatted(UUID.randomUUID(), room);
    }

    private Message sendTextBehind(Caller sender, Long room, Runnable changeWhileTheTextWaits) throws Exception {
        return answerBehind(room, () -> sendText(sender, room), changeWhileTheTextWaits);
    }

    private <T> T answerBehind(Long room, Callable<T> call, Runnable changeWhileItWaits) throws Exception {
        return answerBehind(() -> lockRoom(room), call, changeWhileItWaits);
    }

    private <T> T answerBehind(Runnable hold, Callable<T> call, Runnable changeWhileItWaits) throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<T> waiting = new TransactionTemplate(transactionManager).execute(_ -> {
                hold.run();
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
        return "addChatRoomMembers(input: { chatRoomId: %d, userIds: [%d] })".formatted(room, member.id());
    }

    private static String removal(Long room, Caller member) {
        return "removeChatRoomMember(input: { chatRoomId: %d, userId: %d })".formatted(room, member.id());
    }

    private void addMember(Long room, Caller member) {
        assertThat(ArchiveRaceSupport.typename(sam, addition(room, member))).isEqualTo("AddChatRoomMembersResponse");
    }

    private void removeMember(Long room, Caller member) {
        assertThat(ArchiveRaceSupport.typename(sam, removal(room, member))).isEqualTo("RemoveChatRoomMemberResponse");
    }

    private void changeRole(Long room, Caller member, ChatRoomRole role) {
        chatRoomService.updateChatRoomMemberRole(room, member.id(), role, ArchiveRaceSupport.principal(sam));
    }

    private Message sendPhotoCheckedWhile(Long room, Runnable meanwhile) throws Exception {
        UploadTestFixtures uploads = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        uploads.stubPresign();
        uploads.stubObjectPresent();
        String resourceId =
                uploads.requestUpload(sam.tester(), "chatMedia: { chatRoomId: %d }".formatted(room), "image/png");
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate resource = GameRowLockGate.forResourceMetadata(
                        transactionManager, jdbcTemplate, Long.valueOf(resourceId))) {
            resource.hold();
            Future<Message> sending = pool.submit(() -> send(
                    sam,
                    "mediaMessage: { requestId: \"%s\", chatRoomId: %d, resourceId: %s }"
                            .formatted(UUID.randomUUID(), room, resourceId)));
            resource.awaitWaiterOn("resource_metadata");
            meanwhile.run();
            resource.release();
            return sending.get(10, TimeUnit.SECONDS);
        }
    }

    private static SendTextChatMessageRequest textRequest(Long room) {
        SendTextChatMessageRequest request = new SendTextChatMessageRequest();
        request.setRequestId(UUID.randomUUID());
        request.setChatRoomId(room);
        request.setMessage("Hi");
        return request;
    }

    private void edit(Message text, String content) {
        assertThat(ArchiveRaceSupport.typename(
                        sam,
                        "updateChatMessage(input: { textMessage: { id: %s, content: \"%s\" } })"
                                .formatted(text.id(), content)))
                .isEqualTo("UpdateChatMessageResponse");
    }

    private static String reading(Long room, String messageId) {
        return "readChatRoom(input: { chatRoomId: %d, messageId: %s })".formatted(room, messageId);
    }

    private static Answer read(Caller reader, Long room, String messageId) {
        return reader.tester()
                .document("mutation { %s { type: __typename ... on RefusedError { message } } }"
                        .formatted(reading(room, messageId)))
                .execute()
                .path("readChatRoom")
                .entity(Answer.class)
                .get();
    }

    private static void readUpTo(Caller reader, Long room, Message message) {
        assertThat(read(reader, room, message.id()).type()).isEqualTo("ReadChatRoomResponse");
    }

    private Device connect(Caller person) {
        Device device = new Device(new LinkedBlockingQueue<>());
        subscriptions.add(authenticatedWsTester(person.sub())
                .document(CHAT_EVENTS)
                .executeSubscription()
                .toFlux()
                .map(response -> response.path("chatEvents").entity(Event.class).get())
                .subscribe(device.events()::add));
        return device;
    }

    private static void awaitListening(Device... devices) {
        for (Device device : devices) {
            assertThat(device.next().type()).isEqualTo("ChatEventsStartedEvent");
        }
    }

    private static List<String> statementsOnChats(Runnable call) {
        return StatementCounter.statementsOnEveryThread(call).statements().stream()
                .map(StatementCounter.Statement::sql)
                .filter(sql -> sql.contains("chat_"))
                .toList();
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

    private void dateHalfAMillisecondAfter(Long room, Long laterRoom) {
        jdbcTemplate.update(
                "UPDATE chat_room SET last_message_date = room.last_message_date + interval '0.5 milliseconds'"
                        + " FROM chat_room room WHERE room.id = ? AND chat_room.id = ?",
                room,
                laterRoom);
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

    @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
    private record Answer(String type, String message) {}

    @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
    private record Event(String type, int unreadChatRoomCount, Room chatRoom, Text chatMessage) {}

    @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
    private record Room(Long id, boolean isRead) {}

    @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
    private record Text(String content) {}

    private record Device(BlockingQueue<Event> events) {

        Event next() {
            try {
                Event event = events.poll(10, TimeUnit.SECONDS);
                assertThat(event).as("the next event").isNotNull();
                return event;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }

        List<Event> next(int count) {
            return Stream.generate(this::next).limit(count).toList();
        }
    }
}
