package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import reactor.core.Disposable;
import reactor.core.Disposables;

class ChatRoomFollowsMembershipIntegrationTest extends AbstractIntegrationTest {

    private static final long HELD_BACK_SECONDS = 1;

    private enum Owner {
        LEAGUE("league", "league_membership", "league_id", "archiveLeague(leagueId: %s)"),
        GROUP("casual_group", "group_membership", "group_id", "archiveGroup(groupId: %s)");

        private final String table;
        private final String membershipTable;
        private final String membershipColumn;
        private final String archive;

        Owner(String table, String membershipTable, String membershipColumn, String archive) {
            this.table = table;
            this.membershipTable = membershipTable;
            this.membershipColumn = membershipColumn;
            this.archive = archive;
        }
    }

    private enum Departure {
        REMOVED_FROM_LEAGUE(Owner.LEAGUE, "removeLeagueMember(input: { leagueId: %s, userId: %d })", false),
        LEFT_LEAGUE(Owner.LEAGUE, "leaveLeague(leagueId: %s)", true),
        REMOVED_FROM_GROUP(Owner.GROUP, "removeGroupMember(input: { groupId: %s, userId: %d })", false),
        LEFT_GROUP(Owner.GROUP, "leaveGroup(groupId: %s)", true);

        private final Owner owner;
        private final String mutation;
        private final boolean byThePersonThemselves;

        Departure(Owner owner, String mutation, boolean byThePersonThemselves) {
            this.owner = owner;
            this.mutation = mutation;
            this.byThePersonThemselves = byThePersonThemselves;
        }
    }

    private final Disposable.Composite subscriptions = Disposables.composite();

    @Autowired
    private ChatEventPublisher chatEventPublisher;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    private ChatRoomService chatRoomService;

    @AfterEach
    void disposeSubscriptions() {
        subscriptions.dispose();
    }

    @ParameterizedTest
    @EnumSource(Departure.class)
    void whenTheRoomCannotBeChanged_thePersonStaysInBoth_andTheNextAttemptTakesThemOutOfBoth(Departure departure) {
        Room room = roomWithMember(departure.owner);
        List<ChatEvent> received = eventsFromNowOn(room);
        doThrow(new TransientDataAccessResourceException("the room cannot be changed"))
                .doCallRealMethod()
                .when(chatRoomService)
                .removeSyncedMember(anyLong(), anyLong());

        depart(departure, room);
        awaitEventPublicationsDrained();
        boolean stillAMember = isMember(departure.owner, room);
        boolean stillInTheRoom = canReadRoom(room);

        depart(departure, room);
        awaitEventPublicationsDrained();
        received.clear();
        sendMessage(room);

        assertSoftly(softly -> {
            softly.assertThat(stillAMember)
                    .as("a member after the failed attempt")
                    .isTrue();
            softly.assertThat(stillInTheRoom)
                    .as("in the room after the failed attempt")
                    .isTrue();
            softly.assertThat(isMember(departure.owner, room))
                    .as("a member in the end")
                    .isFalse();
            softly.assertThat(canReadRoom(room)).as("reads the room in the end").isFalse();
            softly.assertThat(received).as("live events in the end").isEmpty();
        });
    }

    @ParameterizedTest
    @EnumSource(Departure.class)
    void aMessageSentRightAfterSomeoneIsGone_doesNotReachThem(Departure departure) {
        Room room = roomWithMember(departure.owner);
        List<ChatEvent> received = eventsFromNowOn(room);
        CountDownLatch messageSent = new CountDownLatch(1);
        doAnswer(invocation -> {
                    messageSent.await(HELD_BACK_SECONDS, TimeUnit.SECONDS);
                    return invocation.callRealMethod();
                })
                .when(chatRoomService)
                .removeSyncedMember(anyLong(), anyLong());

        depart(departure, room);
        sendMessage(room);
        messageSent.countDown();
        awaitEventPublicationsDrained();

        assertThat(isMember(departure.owner, room)).isFalse();
        assertThat(received).noneMatch(ChatMessageSentEvent.class::isInstance);
    }

    @ParameterizedTest
    @EnumSource(Owner.class)
    void whenTheRoomCannotBeClosed_nothingIsArchived_andTheNextAttemptClosesIt(Owner owner) {
        Room room = roomWithMember(owner);
        doThrow(new TransientDataAccessResourceException("the room cannot be changed"))
                .doCallRealMethod()
                .when(chatRoomService)
                .markReadOnly(anyLong());

        run(room.admin(), owner.archive.formatted(room.ownerId()));
        awaitEventPublicationsDrained();
        String statusAfterTheFailure = status(owner, room);

        run(room.admin(), owner.archive.formatted(room.ownerId()));
        awaitEventPublicationsDrained();

        assertSoftly(softly -> {
            softly.assertThat(statusAfterTheFailure).isEqualTo("ACTIVE");
            softly.assertThat(status(owner, room)).isEqualTo("ARCHIVED");
            softly.assertThat(sendMessageOutcome(room)).isEqualTo("RefusedError");
        });
    }

    private Room roomWithMember(Owner owner) {
        HttpGraphQlTester admin = authenticatedTester("follows-admin");
        provisionUser(admin);
        HttpGraphQlTester member = authenticatedTester("follows-member");
        Long memberId = getCurrentUserId(member);
        String ownerId =
                switch (owner) {
                    case LEAGUE -> leagueWithMember(admin, member, memberId);
                    case GROUP -> groupWithMember(admin, memberId);
                };
        Long chatRoomId = jdbcTemplate.queryForObject(
                "SELECT chat_room_id FROM %s WHERE id = ?".formatted(owner.table), Long.class, Long.valueOf(ownerId));
        awaitEventPublicationsDrained();
        return new Room(ownerId, chatRoomId, admin, member, memberId);
    }

    private static String leagueWithMember(HttpGraphQlTester admin, HttpGraphQlTester member, Long memberId) {
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Follows Org"), "Follows League", "PUBLIC");
        fixtures.addMember(leagueId, member, memberId);
        return leagueId;
    }

    private static String groupWithMember(HttpGraphQlTester admin, Long memberId) {
        String groupId = admin.document("""
                        mutation { createGroup(input: { name: "Follows Group", timezone: "America/New_York" }) {
                          ... on CreateGroupResponse { group { id } }
                        } }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
        admin.document("""
                        mutation { addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) { __typename } }
                        """.formatted(groupId, memberId))
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse");
        return groupId;
    }

    private List<ChatEvent> eventsFromNowOn(Room room) {
        List<ChatEvent> received = new CopyOnWriteArrayList<>();
        subscriptions.add(chatEventPublisher
                .events(ArchiveRaceSupport.principal(
                        new ArchiveRaceSupport.Caller(room.member(), room.memberId(), "follows-member")))
                .subscribe(received::add));
        received.clear();
        return received;
    }

    private static void depart(Departure departure, Room room) {
        run(
                departure.byThePersonThemselves ? room.member() : room.admin(),
                departure.mutation.formatted(room.ownerId(), room.memberId()));
    }

    private static void run(HttpGraphQlTester tester, String mutation) {
        tester.document("mutation { %s { __typename } }".formatted(mutation))
                .execute()
                .errors()
                .satisfy(_ -> {});
    }

    private static void sendMessage(Room room) {
        assertThat(sendMessageOutcome(room)).isEqualTo("SendChatMessageResponse");
    }

    private static String sendMessageOutcome(Room room) {
        return room.admin()
                .document("""
                        mutation {
                          sendChatMessage(input: {
                            textMessage: { requestId: "%s", chatRoomId: %d, content: "See you" }
                          }) { __typename }
                        }
                        """.formatted(UUID.randomUUID(), room.chatRoomId()))
                .execute()
                .path("sendChatMessage.__typename")
                .entity(String.class)
                .get();
    }

    private static boolean canReadRoom(Room room) {
        AtomicBoolean readable = new AtomicBoolean();
        room.member()
                .document("""
                        query { chatRoom(id: %d) { chatMessages(last: 10) { edges { node { __typename } } } } }
                        """.formatted(room.chatRoomId()))
                .execute()
                .errors()
                .satisfy(errors -> readable.set(errors.isEmpty()));
        return readable.get();
    }

    private boolean isMember(Owner owner, Room room) {
        return jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM %s WHERE %s = ? AND user_id = ? AND departed_at IS NULL)"
                        .formatted(owner.membershipTable, owner.membershipColumn),
                Boolean.class,
                Long.valueOf(room.ownerId()),
                room.memberId());
    }

    private String status(Owner owner, Room room) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM %s WHERE id = ?".formatted(owner.table),
                String.class,
                Long.valueOf(room.ownerId()));
    }

    private record Room(
            String ownerId, Long chatRoomId, HttpGraphQlTester admin, HttpGraphQlTester member, Long memberId) {}
}
