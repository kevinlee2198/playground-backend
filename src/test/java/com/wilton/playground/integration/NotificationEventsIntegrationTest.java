package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import reactor.core.Disposable;

class NotificationEventsIntegrationTest extends AbstractIntegrationTest {

    private static final String PERSON = "ne-person";
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {};

    @Autowired
    private NotificationEventPublisher notificationEventPublisher;

    private HttpGraphQlTester person;
    private Long personId;

    @BeforeEach
    void setUp() {
        person = authenticatedTester(PERSON);
        personId = getCurrentUserId(person);
    }

    @Test
    void newFollower_raisesTheNumberOnEveryDeviceOfThePerson_andOnNobodyElses() {
        HttpGraphQlTester follower = authenticatedTester("ne-follower");
        Long followerId = getCurrentUserId(follower);
        Long someoneElseId = getCurrentUserId(authenticatedTester("ne-someone-else"));
        try (Device phone = connect(PERSON);
                Device laptop = connect(PERSON);
                Device someoneElse = connect("ne-someone-else")) {
            assertThat(List.of(phone.next(), laptop.next(), someoneElse.next())).containsOnly(new Event(0, null));

            followUser(follower, personId);
            assertThat(List.of(phone.next(), laptop.next())).containsOnly(new Event(1, followerId));

            followUser(person, someoneElseId);
            assertThat(someoneElse.next()).isEqualTo(new Event(1, personId));
        }
    }

    @Test
    void someoneElsesNotification_isNotInTheEvent() {
        Long someoneElseId = getCurrentUserId(authenticatedTester("ne-someone-else"));
        follow("ne-not-yours");
        Long notificationId = Long.valueOf(unreadIds().getFirst());
        try (Device someoneElse = connect("ne-someone-else")) {
            someoneElse.next();

            notificationEventPublisher.publish(new NotificationEvent(someoneElseId, notificationId));

            assertThat(someoneElse.next()).isEqualTo(new Event(0, null));
        }
    }

    @Test
    void markingAsRead_lowersTheNumberOnEveryDevice() {
        follow("ne-read-first");
        follow("ne-read-second");
        try (Device phone = connect(PERSON);
                Device laptop = connect(PERSON)) {
            assertThat(List.of(phone.next(), laptop.next())).containsOnly(new Event(2, null));

            readUpToTheNewest();

            assertThat(List.of(phone.next(), laptop.next())).containsOnly(new Event(0, null));
        }
    }

    @Test
    void markingAgain_succeeds_andSendsNothing() {
        follow("ne-again-first");
        try (Device device = connect(PERSON)) {
            assertThat(device.next()).isEqualTo(new Event(1, null));
            readUpToTheNewest();
            assertThat(device.next()).isEqualTo(new Event(0, null));

            readUpToTheNewest();
            Long followerId = follow("ne-again-second");

            assertThat(device.next()).isEqualTo(new Event(1, followerId));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void withdrawnFollowRequest_leavesTheList_andEveryDeviceGetsTheNumber(boolean wasRead) {
        follow("ne-withdraw-stays");
        makePrivate();
        HttpGraphQlTester requester = authenticatedTester("ne-withdraw");
        provisionUser(requester);
        String requestId = requestToFollow(requester);
        awaitNotificationCount(person, 2);
        if (wasRead) {
            readUpToTheNewest();
        }
        try (Device phone = connect(PERSON);
                Device laptop = connect(PERSON)) {
            assertThat(List.of(phone.next(), laptop.next())).containsOnly(new Event(wasRead ? 0 : 2, null));

            requester
                    .document("mutation { cancelFollowRequest(input: { requestId: %s }) { __typename } }"
                            .formatted(requestId))
                    .execute()
                    .path("cancelFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("CancelFollowRequestResponse");

            assertThat(List.of(phone.next(), laptop.next())).containsOnly(new Event(wasRead ? 0 : 1, null));
            assertThat(notifications()).hasSize(1);
        }
    }

    @Test
    void whatArrivedWhileNobodyWasConnected_isInTheFirstNumber_andIsNotSentAgain() {
        try (Device gone = connect(PERSON)) {
            assertThat(gone.next()).isEqualTo(new Event(0, null));
        }
        follow("ne-absent-first");
        follow("ne-absent-second");

        try (Device back = connect(PERSON)) {
            assertThat(back.next()).isEqualTo(new Event(2, null));

            Long followerId = follow("ne-absent-third");

            assertThat(back.next()).isEqualTo(new Event(3, followerId));
        }
    }

    @Test
    void manyAtOnce_everyEntryOnceOnEachDevice_andTheLastNumberIsTheTotal() throws Exception {
        List<HttpGraphQlTester> followers = followers("ne-many-", 30);
        List<Long> followerIds = followers.stream().map(this::getCurrentUserId).toList();
        try (Device phone = connect(PERSON);
                Device laptop = connect(PERSON)) {
            phone.next();
            laptop.next();

            try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<?>> follows = new ArrayList<>();
                followers.forEach(follower -> follows.add(executor.submit(() -> followUser(follower, personId))));
                for (Future<?> follow : follows) {
                    follow.get(20, TimeUnit.SECONDS);
                }
            }

            for (Device device : List.of(phone, laptop)) {
                List<Event> events = followers.stream().map(_ -> device.next()).toList();
                assertThat(events.stream().map(Event::followerId).toList().containsAll(followerIds))
                        .as("every entry arrives")
                        .isTrue();
                assertThat(events.getLast().unreadCount()).isEqualTo(followers.size());
            }
        }
    }

    @Test
    void oneArrivesWhileThePersonConnects_theLastNumberIsRight() throws Exception {
        List<HttpGraphQlTester> followers = followers("ne-race-", 25);
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int round = 0; round < followers.size(); round++) {
                HttpGraphQlTester follower = followers.get(round);
                WebSocketGraphQlTester connection = authenticatedWsTester(PERSON);
                Future<?> follow = executor.submit(() -> followUser(follower, personId));
                Thread.sleep(2L * round);
                try (Device device = new Device(connection)) {
                    Event event = device.next();
                    assertThat(event.followerId() == null)
                            .as("the first event has no entry")
                            .isTrue();
                    while (event.unreadCount() <= round) {
                        event = device.next();
                    }
                    assertThat(event.unreadCount()).isEqualTo(round + 1);
                    follow.get(20, TimeUnit.SECONDS);
                }
            }
        }
    }

    @Test
    void afterABlock_theNumberIsStillThatOfTheList() {
        follow("ne-block-stays");
        Long blockedId = follow("ne-block-blocked");
        person.document("mutation { blockUser(input: { userId: %d }) { __typename } }".formatted(blockedId))
                .execute()
                .path("blockUser.__typename")
                .entity(String.class)
                .isEqualTo("BlockUserResponse");

        try (Device device = connect(PERSON)) {
            assertThat(device.next().unreadCount())
                    .isEqualTo(unreadIds().size())
                    .isEqualTo(2);
        }
    }

    @Nested
    class Cost {

        @Test
        void connecting_oneStatement() {
            follow("ne-cost-connect");
            WebSocketGraphQlTester connection = authenticatedWsTester(PERSON);

            Statements statements = StatementCounter.statementsOnEveryThread(() -> {
                try (Device device = new Device(connection)) {
                    device.next();
                }
            });

            assertThat(statements.count()).as("%s", statements).isEqualTo(1);
        }

        @Test
        void newFollower_threeStatementsForEachDevice() {
            List<HttpGraphQlTester> followers = followers("ne-cost-follower-", 2);

            Statements alone = statementsOf(() -> followUser(followers.getFirst(), personId), List.of());
            Statements listenedTo =
                    withTwoDevices(devices -> statementsOf(() -> followUser(followers.getLast(), personId), devices));

            assertThat(listenedTo.count() - alone.count())
                    .as("%s%nwithout a device: %s", listenedTo, alone)
                    .isEqualTo(2 * 3);
            assertThat(threadsOf(listenedTo, "select count(n1_0.id) from notification "))
                    .as("the number is not read on the thread that publishes")
                    .hasSize(2)
                    .doesNotContainAnyElementsOf(threadsOf(listenedTo, "insert into notification "));
        }

        private List<String> threadsOf(Statements statements, String beginning) {
            return statements.statements().stream()
                    .filter(statement -> statement.sql().startsWith(beginning))
                    .map(StatementCounter.Statement::thread)
                    .toList();
        }

        @Test
        void markingAsRead_oneUpdateHoweverManyAreMarked_andOneCountForEachDevice() {
            follow("ne-cost-read-one");
            String one = newestDate();
            Statements markingOne = statementsOf(() -> read(one), List.of());
            assertThat(onNotifications(markingOne)).singleElement().asString().startsWith("update notification ");

            IntStream.range(0, 5).forEach(number -> follow("ne-cost-read-several-" + number));
            String several = newestDate();
            Statements markingSeveral = withTwoDevices(devices -> statementsOf(() -> read(several), devices));
            assertThat(onNotifications(markingSeveral))
                    .filteredOn(sql -> sql.startsWith("update notification "))
                    .hasSize(1);
            assertThat(markingSeveral.count() - markingOne.count())
                    .as("%s%none, without a device: %s", markingSeveral, markingOne)
                    .isEqualTo(2);

            Statements again = withTwoDevices(_ -> statementsOf(() -> read(several), List.of()));
            assertThat(onNotifications(again)).singleElement().asString().startsWith("update notification ");
        }

        private List<String> onNotifications(Statements statements) {
            return statements.statements().stream()
                    .map(StatementCounter.Statement::sql)
                    .filter(sql -> sql.contains("notification "))
                    .toList();
        }

        private Statements withTwoDevices(Function<List<Device>, Statements> measure) {
            try (Device phone = connect(PERSON);
                    Device laptop = connect(PERSON)) {
                phone.next();
                laptop.next();
                return measure.apply(List.of(phone, laptop));
            }
        }

        private Statements statementsOf(Runnable change, List<Device> devices) {
            return StatementCounter.statementsOnEveryThread(() -> {
                change.run();
                devices.forEach(Device::next);
                awaitEventPublicationsDrained();
            });
        }
    }

    private Device connect(String keycloakSub) {
        return new Device(authenticatedWsTester(keycloakSub));
    }

    private List<HttpGraphQlTester> followers(String prefix, int count) {
        return IntStream.range(0, count)
                .mapToObj(number -> {
                    HttpGraphQlTester follower = authenticatedTester(prefix + number);
                    provisionUser(follower);
                    return follower;
                })
                .toList();
    }

    private Long follow(String keycloakSub) {
        HttpGraphQlTester follower = authenticatedTester(keycloakSub);
        Long followerId = getCurrentUserId(follower);
        followUser(follower, personId);
        awaitEventPublicationsDrained();
        return followerId;
    }

    private void makePrivate() {
        person.document("""
                        mutation {
                          updateUserPreferences(input: { profileVisibility: PRIVATE }) {
                            ... on UpdateUserPreferencesResponse { preferences { profileVisibility } }
                          }
                        }
                        """)
                .execute()
                .path("updateUserPreferences.preferences.profileVisibility")
                .entity(String.class)
                .isEqualTo("PRIVATE");
    }

    private String requestToFollow(HttpGraphQlTester requester) {
        return requester
                .document("""
                        mutation {
                          followUser(input: { userId: %d }) {
                            ... on FollowRequestSentResponse { followRequest { id } }
                          }
                        }
                        """.formatted(personId))
                .execute()
                .path("followUser.followRequest.id")
                .entity(String.class)
                .get();
    }

    private void readUpToTheNewest() {
        read(newestDate());
    }

    private void read(String upTo) {
        person.document("mutation { readNotifications(input: { upTo: \"%s\" }) { __typename } }".formatted(upTo))
                .execute()
                .path("readNotifications.__typename")
                .entity(String.class)
                .isEqualTo("ReadNotificationsResponse");
    }

    private String newestDate() {
        return (String) notifications().getFirst().get("createdDate");
    }

    private List<Map<String, Object>> notifications() {
        return person.document("query { notifications(first: 50) { edges { node { id isRead createdDate } } } }")
                .execute()
                .path("notifications.edges[*].node")
                .entityList(MAP)
                .get();
    }

    private List<String> unreadIds() {
        return notifications().stream()
                .filter(notification -> Boolean.FALSE.equals(notification.get("isRead")))
                .map(notification -> (String) notification.get("id"))
                .toList();
    }

    private record Event(int unreadCount, Long followerId) {}

    private static final class Device implements AutoCloseable {
        private final BlockingQueue<Event> events = new LinkedBlockingQueue<>();
        private final Disposable subscription;

        Device(WebSocketGraphQlTester connection) {
            subscription = connection
                    .document("""
                            subscription {
                              notificationEvents {
                                unreadCount
                                notification { __typename id ... on NewFollowerNotification { follower { id } } }
                              }
                            }
                            """)
                    .executeSubscription()
                    .toFlux()
                    .map(response ->
                            response.path("notificationEvents").entity(MAP).get())
                    .map(event -> new Event((Integer) event.get("unreadCount"), followerId(event.get("notification"))))
                    .subscribe(events::add);
        }

        private static Long followerId(Object notification) {
            return notification instanceof Map<?, ?> entry && entry.get("follower") instanceof Map<?, ?> follower
                    ? Long.valueOf((String) follower.get("id"))
                    : null;
        }

        Event next() {
            try {
                Event event = events.poll(10, TimeUnit.SECONDS);
                assertThat(event != null).as("an event arrives").isTrue();
                return event;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void close() {
            subscription.dispose();
        }
    }
}
