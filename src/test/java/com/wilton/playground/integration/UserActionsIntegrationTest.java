package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatementCounter.preparedStatements;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.wilton.playground.common.shared.Action;
import com.wilton.playground.integration.StatementCounter.Statements;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.graphql.test.tester.GraphQlTester;

class UserActionsIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String CAN_UPDATE = "canUpdate: can(action: UPDATE)";
    private static final String CAN_MESSAGE = "canMessage: can(action: SEND_MESSAGE)";

    private enum Relation {
        STRANGERS(false),
        ONLY_THE_VIEWER_FOLLOWS(false),
        ONLY_THE_OTHER_FOLLOWS(false),
        THE_OTHER_FOLLOWS_AND_THE_VIEWER_ASKED_TO(false),
        FOLLOW_EACH_OTHER(true),
        FOLLOWED_EACH_OTHER_UNTIL_THE_VIEWER_BLOCKED(false),
        FOLLOWED_EACH_OTHER_UNTIL_THE_OTHER_BLOCKED(false);

        private final boolean mayMessage;

        Relation(boolean mayMessage) {
            this.mayMessage = mayMessage;
        }
    }

    private record Can(boolean update, boolean message) {}

    private Account viewer;
    private Account other;

    @BeforeEach
    void twoPeople() {
        viewer = account("uac-viewer");
        other = account("uac-other");
    }

    @ParameterizedTest
    @EnumSource(Relation.class)
    void thePageIsTold_whatOpeningAChatThenDoes(Relation relation) {
        String sharedGroup = groupOfBoth();
        relate(relation);

        Can can = canAsAMemberOf(sharedGroup, other);

        assertThat(can).isEqualTo(new Can(false, relation.mayMessage));
        assertThat(openDirectChat(other)).isEqualTo(can.message() ? "CreateDirectMessageResponse" : REFUSED);
    }

    @Test
    void oneself_mayBeChanged_andNotWrittenTo() {
        assertThat(canAsAMemberOf(groupOfBoth(), viewer)).isEqualTo(new Can(true, false));
        assertThat(openDirectChat(viewer)).isEqualTo(REFUSED);
    }

    @Test
    void signedOut_mayDoNeither_withoutAnyRead() {
        Statements withoutTheActions = preparedStatements(() -> user(graphQlTester, "id"));
        Statements withTheActions =
                preparedStatements(() -> assertThat(can(user(graphQlTester, CAN_UPDATE + " " + CAN_MESSAGE)))
                        .isEqualTo(new Can(false, false)));

        assertThat(withTheActions.count()).as("%s", withTheActions).isEqualTo(withoutTheActions.count());
        graphQlTester
                .document(
                        "mutation { createDirectMessage(input: { userId: %s }) { __typename } }".formatted(other.id()))
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors).isNotEmpty());
    }

    @Test
    void aListOfPeople_costsTheTwoReadsOfTheFollows_howeverManyItHas() {
        for (int number = 1; number <= 20; number++) {
            Account person = account("manypeople%02d".formatted(number));
            if (number <= 3) {
                makeMutualFollows(viewer.tester(), viewer.id(), person.tester(), person.id());
            }
        }

        assertSoftly(softly -> {
            for (int size : List.of(1, 20)) {
                Statements plain = preparedStatements(() -> search(size, "id"));
                Statements update = preparedStatements(() -> search(size, CAN_UPDATE));
                Statements both = preparedStatements(() -> search(size, CAN_UPDATE + " " + CAN_MESSAGE));

                softly.assertThat(update.count() - plain.count())
                        .as("UPDATE for %d people, %s", size, update)
                        .isZero();
                softly.assertThat(both.count() - plain.count())
                        .as("both actions for %d people, %s", size, both)
                        .isEqualTo(2);
            }
            softly.assertThat(search(20, CAN_MESSAGE))
                    .filteredOn(person -> (boolean) person.get("canMessage"))
                    .hasSize(3);
        });
    }

    @Test
    void anyOtherActionAskedOfAPerson_isABadRequest_andNotANo() {
        assertSoftly(softly -> {
            for (Action action : EnumSet.complementOf(EnumSet.of(Action.UPDATE, Action.SEND_MESSAGE))) {
                viewer.tester()
                        .document("query { user(input: { id: %s }) { can(action: %s) } }".formatted(other.id(), action))
                        .execute()
                        .errors()
                        .satisfy(errors -> softly.assertThat(errors)
                                .as("%s", action)
                                .singleElement()
                                .satisfies(error -> {
                                    assertThat(error.getPath()).endsWith("can");
                                    assertThat(String.valueOf(error.getErrorType()))
                                            .isEqualTo("BAD_REQUEST");
                                }));
            }
        });
    }

    private void relate(Relation relation) {
        switch (relation) {
            case STRANGERS -> {}
            case ONLY_THE_VIEWER_FOLLOWS -> followUser(viewer.tester(), other.id());
            case ONLY_THE_OTHER_FOLLOWS -> followUser(other.tester(), viewer.id());
            case THE_OTHER_FOLLOWS_AND_THE_VIEWER_ASKED_TO -> {
                followUser(other.tester(), viewer.id());
                setVisibility(other, "PRIVATE");
                assertThat(follow(viewer, other)).isEqualTo("FollowRequestSentResponse");
            }
            case FOLLOW_EACH_OTHER -> followEachOther(viewer, other);
            case FOLLOWED_EACH_OTHER_UNTIL_THE_VIEWER_BLOCKED -> {
                followEachOther(viewer, other);
                assertThat(block(viewer, other)).isEqualTo("BlockUserResponse");
            }
            case FOLLOWED_EACH_OTHER_UNTIL_THE_OTHER_BLOCKED -> {
                followEachOther(viewer, other);
                assertThat(block(other, viewer)).isEqualTo("BlockUserResponse");
            }
        }
    }

    private String groupOfBoth() {
        Account founder = account("uac-founder");
        followEachOther(founder, viewer);
        followEachOther(founder, other);
        Map<String, Object> created = mutation(
                founder,
                "createGroupChat(input: { requestId: \"%s\", name: \"Shared\", userIds: [%s, %s] })"
                        .formatted(UUID.randomUUID(), viewer.id(), other.id()),
                "... on CreateGroupChatResponse { chatRoom { id } }");
        return (String) ((Map<?, ?>) created.get("chatRoom")).get("id");
    }

    private Can canAsAMemberOf(String group, Account person) {
        GraphQlTester.Response response = viewer.tester()
                .document("query { chatRoom(id: %s) { members(first: 3) { edges { node { user { id %s %s } } } } } }"
                        .formatted(group, CAN_UPDATE, CAN_MESSAGE))
                .execute();
        response.errors().verify();
        return can(response.path("chatRoom.members.edges[*].node.user").entityList(MAP).get().stream()
                .filter(user -> person.id().toString().equals(user.get("id")))
                .findFirst()
                .orElseThrow());
    }

    private static Can can(Map<String, Object> user) {
        return new Can((boolean) user.get("canUpdate"), (boolean) user.get("canMessage"));
    }

    private Map<String, Object> user(GraphQlTester reader, String fields) {
        GraphQlTester.Response response = reader.document(
                        "query { user(input: { id: %s }) { %s } }".formatted(other.id(), fields))
                .execute();
        response.errors().verify();
        return response.path("user").entity(MAP).get();
    }

    private List<Map<String, Object>> search(int size, String fields) {
        GraphQlTester.Response response =
                viewer.tester().document("""
                        query { searchUsers(input: { query: "manypeople" }, first: %d) { edges { node { %s } } } }
                        """.formatted(size, fields)).execute();
        response.errors().verify();
        return response.path("searchUsers.edges[*].node")
                .entityList(MAP)
                .hasSize(size)
                .get();
    }

    private String openDirectChat(Account person) {
        return (String) mutation(viewer, "createDirectMessage(input: { userId: %s })".formatted(person.id()), "")
                .get("__typename");
    }

    private void followEachOther(Account one, Account two) {
        makeMutualFollows(one.tester(), one.id(), two.tester(), two.id());
    }
}
