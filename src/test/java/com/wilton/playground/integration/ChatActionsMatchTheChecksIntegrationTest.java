package com.wilton.playground.integration;

import static com.wilton.playground.common.shared.Action.ADD_MEMBER;
import static com.wilton.playground.common.shared.Action.CHANGE_ROLE;
import static com.wilton.playground.common.shared.Action.LEAVE;
import static com.wilton.playground.common.shared.Action.MODERATE_MESSAGES;
import static com.wilton.playground.common.shared.Action.REMOVE;
import static com.wilton.playground.common.shared.Action.SEND_MESSAGE;
import static com.wilton.playground.integration.ChatActionsMatchTheChecksIntegrationTest.Person.ADMIN;
import static com.wilton.playground.integration.ChatActionsMatchTheChecksIntegrationTest.Person.MEMBER;
import static com.wilton.playground.integration.ChatActionsMatchTheChecksIntegrationTest.Person.OTHER_ADMIN;
import static com.wilton.playground.integration.ChatActionsMatchTheChecksIntegrationTest.Person.OWNER;
import static com.wilton.playground.integration.ChatActionsMatchTheChecksIntegrationTest.Place.ARCHIVED_CASUAL_GROUP;
import static com.wilton.playground.integration.ChatActionsMatchTheChecksIntegrationTest.Place.ARCHIVED_LEAGUE;
import static com.wilton.playground.integration.ChatActionsMatchTheChecksIntegrationTest.Place.DIRECT;
import static com.wilton.playground.integration.ChatActionsMatchTheChecksIntegrationTest.Place.DIRECT_UNFOLLOWED;
import static com.wilton.playground.integration.ChatActionsMatchTheChecksIntegrationTest.Place.GROUP;
import static com.wilton.playground.integration.ChatActionsMatchTheChecksIntegrationTest.Place.LEAGUE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.notification.service.ChatActions;
import com.wilton.playground.notification.service.ChatQuestion;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.util.StringUtils;

class ChatActionsMatchTheChecksIntegrationTest extends AbstractFollowIntegrationTest {

    private static final Set<Action> ABOUT_A_CHAT = Set.of(SEND_MESSAGE, ADD_MEMBER, MODERATE_MESSAGES, LEAVE);
    private static final Set<Action> ABOUT_A_MEMBER = Set.of(REMOVE, CHANGE_ROLE);

    @MockitoSpyBean
    private PermissionService permissionService;

    @Autowired
    private ChatActions chatActions;

    enum Person {
        OWNER,
        ADMIN,
        OTHER_ADMIN,
        MEMBER
    }

    enum Place {
        GROUP(OWNER, ADMIN, OTHER_ADMIN, MEMBER),
        DIRECT(OWNER, MEMBER),
        DIRECT_UNFOLLOWED(OWNER, MEMBER),
        LEAGUE(ADMIN, MEMBER),
        ARCHIVED_LEAGUE(ADMIN, MEMBER),
        CASUAL_GROUP(ADMIN, MEMBER),
        ARCHIVED_CASUAL_GROUP(ADMIN, MEMBER);

        private final List<Person> people;

        Place(Person... people) {
            this.people = List.of(people);
        }
    }

    enum Press {
        SEND(
                SEND_MESSAGE,
                "sendChatMessage(input: { textMessage: { requestId: \"%5$s\", chatRoomId: %1$s, content: \"Hi\" } })"),
        ADD(ADD_MEMBER, "addChatRoomMembers(input: { chatRoomId: %1$s, userIds: [%3$s] })"),
        DELETE_THEIR_MESSAGE(MODERATE_MESSAGES, "deleteChatMessage(input: { id: %4$s })"),
        LEAVE_THE_CHAT(LEAVE, "leaveChatRoom(input: { chatRoomId: %1$s })"),
        REMOVE_THEM(REMOVE, "removeChatRoomMember(input: { chatRoomId: %1$s, userId: %2$s })"),
        MAKE_MEMBER(CHANGE_ROLE, "updateChatRoomMemberRole(input: { chatRoomId: %1$s, userId: %2$s, role: MEMBER })"),
        MAKE_ADMIN(CHANGE_ROLE, "updateChatRoomMemberRole(input: { chatRoomId: %1$s, userId: %2$s, role: ADMIN })"),
        MAKE_OWNER(CHANGE_ROLE, "updateChatRoomMemberRole(input: { chatRoomId: %1$s, userId: %2$s, role: OWNER })");

        private final Action action;
        private final String mutation;

        Press(Action action, String mutation) {
            this.action = action;
            this.mutation = mutation;
        }

        private String call(String room, Long other, Long newcomer, Long message) {
            return mutation.formatted(room, other, newcomer, message, UUID.randomUUID());
        }
    }

    private record Row(Press press, Person viewer, Person other, Place place) {

        @Override
        public String toString() {
            return "%s by %s, to %s, %s".formatted(press, viewer, other, place);
        }
    }

    private record Viewer(Person person, Place place) {}

    private record Scene(String room, Map<Person, Account> people) {}

    private record Cost(long statements, long policyRequests) {

        Cost plus(long moreStatements, long morePolicyRequests) {
            return new Cost(statements + moreStatements, policyRequests + morePolicyRequests);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void thePageIsTold_whatTheActionThenDoes(Row row) {
        Press press = row.press();
        Scene scene = scene(row.place());
        Account viewer = scene.people().get(row.viewer());
        Account other = scene.people().get(row.other());
        Account newcomer = friendOf(viewer, "cam-newcomer");

        boolean offered = offered(viewer, scene.room(), press.action, other);
        String answer = (String) mutation(
                        viewer, press.call(scene.room(), other.id(), newcomer.id(), messageOf(other, scene.room())), "")
                .get("__typename");

        assertThat(answer)
                .as("after the page was told %s", offered)
                .isEqualTo(offered ? responseOf(press.mutation) : "RefusedError");
    }

    private static Stream<Row> rows() {
        return viewers()
                .filter(viewer -> viewer.person() != OTHER_ADMIN)
                .flatMap(viewer -> Arrays.stream(Press.values())
                        .flatMap(press -> othersFor(press, viewer)
                                .map(other -> new Row(press, viewer.person(), other, viewer.place()))));
    }

    private static Stream<Viewer> viewers() {
        return Arrays.stream(Place.values())
                .flatMap(place -> place.people.stream().map(person -> new Viewer(person, place)));
    }

    private static Stream<Person> othersFor(Press press, Viewer viewer) {
        List<Person> people = viewer.place().people;
        return switch (press) {
            case SEND, ADD, LEAVE_THE_CHAT, DELETE_THEIR_MESSAGE ->
                people.stream().filter(person -> person != viewer.person()).limit(1);
            case REMOVE_THEM -> people.stream();
            case MAKE_MEMBER -> people.stream().filter(person -> person != MEMBER);
            case MAKE_ADMIN, MAKE_OWNER -> Stream.of(MEMBER);
        };
    }

    @Test
    void whoIsOfferedWhat() {
        Scene group = scene(GROUP);
        Scene direct = scene(DIRECT);
        Scene unfollowed = scene(DIRECT_UNFOLLOWED);
        Scene league = scene(LEAGUE);
        Scene archived = scene(ARCHIVED_LEAGUE);
        Scene archivedGroup = scene(ARCHIVED_CASUAL_GROUP);

        assertSoftly(softly -> {
            softly.assertThat(offers(group, OWNER))
                    .containsExactlyInAnyOrder(SEND_MESSAGE, ADD_MEMBER, MODERATE_MESSAGES, REMOVE, CHANGE_ROLE);
            softly.assertThat(offers(group, ADMIN))
                    .containsExactlyInAnyOrder(SEND_MESSAGE, ADD_MEMBER, MODERATE_MESSAGES, LEAVE, REMOVE);
            softly.assertThat(offers(group, MEMBER)).containsExactlyInAnyOrder(SEND_MESSAGE, LEAVE);
            softly.assertThat(offers(direct, OWNER)).containsExactly(SEND_MESSAGE);
            softly.assertThat(offers(unfollowed, OWNER)).isEmpty();
            softly.assertThat(offers(league, ADMIN)).containsExactlyInAnyOrder(SEND_MESSAGE, MODERATE_MESSAGES);
            softly.assertThat(offers(archived, ADMIN)).containsExactly(MODERATE_MESSAGES);
            softly.assertThat(offers(archivedGroup, ADMIN)).containsExactly(MODERATE_MESSAGES);
        });
    }

    @Test
    void aList_costsTheSame_howeverManyChatsItHas() {
        Account viewer = account("cam-reader");
        for (int number = 0; number < 3; number++) {
            createdRoom(
                    viewer,
                    "createGroupChat(input: { requestId: \"%s\", name: \"Many\", userIds: [%s] })"
                            .formatted(
                                    UUID.randomUUID(),
                                    friendOf(viewer, "cam-in-a-group-" + number).id()));
        }
        for (int number = 0; number < 3; number++) {
            createdRoom(
                    viewer,
                    "createDirectMessage(input: { userId: %s })"
                            .formatted(friendOf(viewer, "cam-direct-" + number).id()));
        }
        Cost withoutTheActions = costOf(() -> assertThat(chats(viewer, 6, "id")).hasSize(6));

        Cost ofOne =
                costOf(() -> assertThat(chats(viewer, 1, asked(ABOUT_A_CHAT))).hasSize(1));
        Cost ofSix =
                costOf(() -> assertThat(chats(viewer, 6, asked(ABOUT_A_CHAT))).hasSize(6));

        assertThat(ofSix)
                .as("the chats, their members, and the follows in both directions")
                .isEqualTo(withoutTheActions.plus(4, 1));
        assertThat(ofOne).isEqualTo(ofSix);
    }

    @Test
    void aChatWithItsMembers_costsTheSame_howeverManyMembersItHas_andNoPolicyRequestForAPlainMembersRows() {
        Scene group = scene(GROUP);
        String withoutTheActions = "id members(first: 50) { edges { node { id } } }";
        String ofTheMembers = "id members(first: %d) { edges { node { " + asked(ABOUT_A_MEMBER) + " } } }";

        Cost ownersPage = costOf(() -> chat(group, OWNER, withoutTheActions));
        Cost membersPage = costOf(() -> chat(group, MEMBER, withoutTheActions));

        assertSoftly(softly -> {
            softly.assertThat(costOf(() -> chat(group, OWNER, ofTheMembers.formatted(2))))
                    .isEqualTo(ownersPage.plus(2, 1));
            softly.assertThat(costOf(() -> chat(group, OWNER, ofTheMembers.formatted(50))))
                    .isEqualTo(ownersPage.plus(2, 1));
            softly.assertThat(costOf(() -> chat(group, MEMBER, ofTheMembers.formatted(50))))
                    .isEqualTo(membersPage.plus(2, 0));
            softly.assertThat(costOf(() -> chat(group, OWNER, asked(ABOUT_A_CHAT) + " " + ofTheMembers.formatted(50))))
                    .isEqualTo(ownersPage.plus(4, 2));
        });
    }

    @Test
    void aChatThePersonIsNotIn_andAMissingOne_areBothNo() {
        Scene group = scene(GROUP);
        Long hidden = Long.valueOf(group.room());
        Long member = group.people().get(MEMBER).id();
        Account stranger = account("cam-stranger");
        PlaygroundPrincipal principal =
                ArchiveRaceSupport.principal(new Caller(stranger.tester(), stranger.id(), "cam-stranger"));

        for (Long room : List.of(hidden, Long.MAX_VALUE)) {
            Set<ChatQuestion> questions = Stream.concat(
                            ABOUT_A_CHAT.stream().map(action -> ChatQuestion.ofChat(room, action)),
                            ABOUT_A_MEMBER.stream().map(action -> ChatQuestion.ofMember(room, member, action)))
                    .collect(Collectors.toSet());

            assertThat(chatActions.can(questions, principal))
                    .containsOnlyKeys(questions)
                    .doesNotContainValue(true);
        }
    }

    @Test
    void aChatAskedToRemove_andAMemberAskedToSend_areErrors() {
        Scene group = scene(GROUP);

        assertSoftly(softly -> {
            for (String nonsense : List.of(
                    "can(action: REMOVE)", "members(first: 1) { edges { node { can(action: SEND_MESSAGE) } } }")) {
                executed(group, OWNER, nonsense)
                        .errors()
                        .satisfy(errors -> softly.assertThat(errors)
                                .singleElement()
                                .satisfies(error -> assertThat(error.getPath()).endsWith("can")));
            }
        });
    }

    private static boolean offered(Account viewer, String room, Action action, Account other) {
        String can = "can(action: %s)".formatted(action);
        if (ABOUT_A_CHAT.contains(action)) {
            return viewer.tester()
                    .document("query { chatRoom(id: %s) { %s } }".formatted(room, can))
                    .execute()
                    .path("chatRoom.can")
                    .entity(Boolean.class)
                    .get();
        }
        return viewer.tester()
                .document("query { chatRoom(id: %s) { members(first: 50) { edges { node { user { id } %s } } } } }"
                        .formatted(room, can))
                .execute()
                .path("chatRoom.members.edges[?(@.node.user.id == '%s')].node.can".formatted(other.id()))
                .entityList(Boolean.class)
                .hasSize(1)
                .get()
                .getFirst();
    }

    private static Set<Action> offers(Scene scene, Person viewer) {
        GraphQlTester.Response response = executed(
                scene,
                viewer,
                asked(ABOUT_A_CHAT) + " members(first: 50) { edges { node { " + asked(ABOUT_A_MEMBER) + " } } }");
        return Stream.concat(
                        ABOUT_A_CHAT.stream()
                                .filter(action -> response.path("chatRoom." + action)
                                        .entity(Boolean.class)
                                        .get()),
                        ABOUT_A_MEMBER.stream()
                                .filter(action -> response.path("chatRoom.members.edges[*].node." + action)
                                        .entityList(Boolean.class)
                                        .get()
                                        .contains(true)))
                .collect(Collectors.toSet());
    }

    private static String asked(Set<Action> actions) {
        return actions.stream()
                .map(action -> "%1$s: can(action: %1$s)".formatted(action))
                .collect(Collectors.joining(" "));
    }

    private static GraphQlTester.Response executed(Scene scene, Person viewer, String selection) {
        return scene.people()
                .get(viewer)
                .tester()
                .document("query { chatRoom(id: %s) { %s } }".formatted(scene.room(), selection))
                .execute();
    }

    private static void chat(Scene scene, Person viewer, String selection) {
        executed(scene, viewer, selection).errors().verify();
    }

    private static List<Object> chats(Account viewer, int first, String selection) {
        return viewer.tester()
                .document("query { chatRooms(first: %d) { edges { node { %s } } } }".formatted(first, selection))
                .execute()
                .path("chatRooms.edges")
                .entityList(Object.class)
                .get();
    }

    private Cost costOf(Runnable call) {
        clearInvocations(permissionService);
        long statements = StatementCounter.preparedStatements(call).count();
        return new Cost(
                statements, mockingDetails(permissionService).getInvocations().size());
    }

    private Scene scene(Place place) {
        Map<Person, Account> people = new EnumMap<>(Person.class);
        for (Person person : place.people) {
            people.put(person, account("cam-%s-%s".formatted(place, person)));
        }
        Account founder = people.get(place.people.getFirst());
        Account member = people.get(MEMBER);
        return switch (place) {
            case GROUP -> {
                List<Account> others = List.of(people.get(ADMIN), people.get(OTHER_ADMIN), member);
                others.forEach(other -> followEachOther(founder, other));
                String room = createdRoom(
                        founder,
                        "createGroupChat(input: { requestId: \"%s\", name: \"Weekend\", userIds: %s })"
                                .formatted(
                                        UUID.randomUUID(),
                                        others.stream().map(Account::id).toList()));
                for (Person admin : List.of(ADMIN, OTHER_ADMIN)) {
                    change(
                            founder,
                            Press.MAKE_ADMIN.call(room, people.get(admin).id(), null, null));
                }
                yield written(room, people);
            }
            case DIRECT, DIRECT_UNFOLLOWED -> {
                followEachOther(founder, member);
                Scene scene = written(
                        createdRoom(founder, "createDirectMessage(input: { userId: %s })".formatted(member.id())),
                        people);
                if (place == DIRECT_UNFOLLOWED) {
                    change(member, "unfollowUser(input: { userId: %s })".formatted(founder.id()));
                }
                yield scene;
            }
            case LEAGUE, ARCHIVED_LEAGUE -> {
                LeagueTestFixtures leagues = new LeagueTestFixtures(founder.tester());
                String league = leagues.createLeague(leagues.createOrganization("Chat Org"), "Chat League", "PUBLIC");
                leagues.addMember(league, member.tester(), member.id());
                Scene scene = written(roomOf("league", league), people);
                if (place == ARCHIVED_LEAGUE) {
                    archive(founder, "archiveLeague(leagueId: %s)".formatted(league), scene.room());
                }
                yield scene;
            }
            case CASUAL_GROUP, ARCHIVED_CASUAL_GROUP -> {
                GroupTestFixtures groups = new GroupTestFixtures(founder.tester());
                String group = groups.createGroup("Chat Group");
                groups.addGroupMember(group, member.id());
                Scene scene = written(roomOf("casual_group", group), people);
                if (place == ARCHIVED_CASUAL_GROUP) {
                    archive(founder, "archiveGroup(groupId: %s)".formatted(group), scene.room());
                }
                yield scene;
            }
        };
    }

    private void archive(Account founder, String call, String room) {
        change(founder, call);
        awaitEventPublicationsDrained();
        assertThat(jdbcTemplate.queryForObject(
                        "select read_only_at is not null from chat_room where id = ?",
                        Boolean.class,
                        Long.valueOf(room)))
                .isTrue();
    }

    private String roomOf(String table, String id) {
        awaitEventPublicationsDrained();
        return jdbcTemplate.queryForObject(
                "select chat_room_id from " + table + " where id = ?", String.class, Long.valueOf(id));
    }

    private static Scene written(String room, Map<Person, Account> people) {
        people.values().forEach(person -> change(person, Press.SEND.call(room, null, null, null)));
        return new Scene(room, people);
    }

    private Long messageOf(Account sender, String room) {
        return jdbcTemplate.queryForObject(
                "select id from chat_message where room_id = ? and sender_id = ?",
                Long.class,
                Long.valueOf(room),
                sender.id());
    }

    private static String createdRoom(Account founder, String call) {
        Map<String, Object> created =
                mutation(founder, call, "... on %s { chatRoom { id } }".formatted(responseOf(call)));
        return (String) ((Map<?, ?>) created.get("chatRoom")).get("id");
    }

    private static String responseOf(String call) {
        return StringUtils.capitalize(call.substring(0, call.indexOf('('))) + "Response";
    }

    private static void change(Account caller, String call) {
        assertThat((String) mutation(caller, call, "").get("__typename")).endsWith("Response");
    }

    private Account friendOf(Account friend, String sub) {
        Account account = account(sub);
        followEachOther(friend, account);
        return account;
    }

    private void followEachOther(Account one, Account two) {
        makeMutualFollows(one.tester(), one.id(), two.tester(), two.id());
    }
}
