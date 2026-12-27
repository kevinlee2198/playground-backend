package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

class PeopleActionsIntegrationTest extends AbstractFollowIntegrationTest {

    private enum Tie {
        I_FOLLOW,
        FOLLOWS_ME,
        I_ASKED,
        ASKED_ME,
        I_BLOCKED,
        BLOCKED_ME
    }

    private enum Relation {
        STRANGER,
        PRIVATE_STRANGER,
        SOMEBODY_I_FOLLOW(Tie.I_FOLLOW),
        FOLLOWER(Tie.FOLLOWS_ME),
        FOLLOWS_AND_FOLLOWED(Tie.I_FOLLOW, Tie.FOLLOWS_ME),
        SOMEBODY_I_ASKED(Tie.I_ASKED),
        SOMEBODY_WHO_ASKED_ME(Tie.ASKED_ME),
        SOMEBODY_I_BLOCKED(Tie.I_BLOCKED),
        SOMEBODY_WHO_BLOCKED_ME(Tie.BLOCKED_ME),
        BLOCKED_BOTH_WAYS(Tie.I_BLOCKED, Tie.BLOCKED_ME),
        MISSING_PERSON,
        MYSELF;

        private final Set<Tie> ties;

        Relation(Tie... ties) {
            this.ties = Set.of(ties);
        }
    }

    private enum PeopleAction {
        FOLLOW("followUser", "... on FollowUserResponse { user { id } }"),
        UNFOLLOW("unfollowUser", "... on UnfollowUserResponse { userId user { id username } wasMutualFollow }"),
        REMOVE_FOLLOWER("removeFollower", "... on RemoveFollowerResponse { userId }"),
        BLOCK("blockUser", "... on BlockUserResponse { userId }"),
        UNBLOCK("unblockUser", "... on UnblockUserResponse { userId }");

        private final String mutation;
        private final String selection;

        PeopleAction(String mutation, String selection) {
            this.mutation = mutation;
            this.selection = selection;
        }

        private String success() {
            return Character.toUpperCase(mutation.charAt(0)) + mutation.substring(1) + "Response";
        }
    }

    private enum RequestAction {
        APPROVE("approveFollowRequest"),
        DECLINE("declineFollowRequest"),
        CANCEL("cancelFollowRequest");

        private final String mutation;

        RequestAction(String mutation) {
            this.mutation = mutation;
        }
    }

    private enum NotMine {
        ENDED_BY_THE_OTHER_PERSON,
        REMOVED_BY_A_BLOCK,
        FOR_THE_OTHER_PERSON_TO_ANSWER,
        BETWEEN_TWO_OTHERS
    }

    private Account me;

    @BeforeEach
    void signIn() {
        me = account("people-me");
    }

    static Stream<Arguments> everyActionAndRelation() {
        return Stream.of(PeopleAction.values())
                .flatMap(action -> Stream.of(Relation.values())
                        .map(relation -> Arguments.of(action, relation, expectedAnswer(action, relation))));
    }

    private static String expectedAnswer(PeopleAction action, Relation relation) {
        return switch (relation) {
            case MYSELF -> REFUSED;
            case MISSING_PERSON ->
                Set.of(PeopleAction.FOLLOW, PeopleAction.BLOCK).contains(action) ? REFUSED : action.success();
            case SOMEBODY_I_BLOCKED, SOMEBODY_WHO_BLOCKED_ME, BLOCKED_BOTH_WAYS ->
                action == PeopleAction.FOLLOW ? REFUSED : action.success();
            case PRIVATE_STRANGER, SOMEBODY_I_ASKED ->
                action == PeopleAction.FOLLOW ? "FollowRequestSentResponse" : action.success();
            default -> action.success();
        };
    }

    @ParameterizedTest
    @MethodSource("everyActionAndRelation")
    void everyAction_forEveryRelation(PeopleAction action, Relation relation, String expected) {
        Account other = related(relation);
        assertThat(tiesTo(other)).isEqualTo(relation.ties);

        assertThat(answer(action, other).get("__typename")).isEqualTo(expected);

        assertThat(tiesTo(other)).isEqualTo(tiesAfter(action, relation, expected));
    }

    static Stream<Arguments> relationsAnsweredLikeAMissingPerson() {
        return Stream.concat(
                Stream.of(PeopleAction.FOLLOW, PeopleAction.BLOCK).map(action -> Arguments.of(action, Relation.MYSELF)),
                Stream.of(PeopleAction.values())
                        .filter(action -> action != PeopleAction.BLOCK)
                        .flatMap(action -> Stream.of(
                                        Relation.STRANGER,
                                        Relation.SOMEBODY_I_BLOCKED,
                                        Relation.SOMEBODY_WHO_BLOCKED_ME,
                                        Relation.BLOCKED_BOTH_WAYS)
                                .filter(relation -> action != PeopleAction.FOLLOW || relation != Relation.STRANGER)
                                .map(relation -> Arguments.of(action, relation))));
    }

    @ParameterizedTest
    @MethodSource("relationsAnsweredLikeAMissingPerson")
    void aBlockedPersonAndAMissingPerson_getTheSameAnswer(PeopleAction action, Relation relation) {
        assertThat(answerApartFromTheId(action, related(relation)))
                .isEqualTo(answerApartFromTheId(action, related(Relation.MISSING_PERSON)));
    }

    @ParameterizedTest
    @EnumSource(names = {"STRANGER", "SOMEBODY_I_BLOCKED", "SOMEBODY_WHO_BLOCKED_ME", "BLOCKED_BOTH_WAYS"})
    void blocking_getsTheSameAnswer_whoeverBlockedFirst(Relation relation) {
        assertThat(answerApartFromTheId(PeopleAction.BLOCK, related(relation)))
                .isEqualTo(Map.of("__typename", "BlockUserResponse", "userId", "the id that was sent"));
    }

    static Stream<Arguments> everyRequestActionAndReason() {
        return Stream.of(RequestAction.values())
                .flatMap(action -> Stream.of(NotMine.values()).map(reason -> Arguments.of(action, reason)));
    }

    @ParameterizedTest
    @MethodSource("everyRequestActionAndReason")
    void aRequestThatIsNotMineToAnswer_isRefusedLikeAnUnknownOne(RequestAction action, NotMine reason) {
        Long requestId = requestThatIsNotMine(action, reason);
        long requestsBefore = allRequests();

        Map<String, Object> refusal = answer(action, requestId);

        assertThat(refusal.get("__typename")).isEqualTo(REFUSED);
        assertThat(refusal).isEqualTo(answer(action, Long.MAX_VALUE));
        assertThat(allRequests()).isEqualTo(requestsBefore);
    }

    private Account related(Relation relation) {
        if (relation == Relation.MYSELF) {
            return me;
        }
        if (relation == Relation.MISSING_PERSON) {
            return new Account(null, nativeId());
        }
        Account other = account("people-other");
        if (relation == Relation.PRIVATE_STRANGER) {
            setVisibility(other, "PRIVATE");
        }
        relation.ties.forEach(tie -> make(tie, other));
        return other;
    }

    private void make(Tie tie, Account other) {
        switch (tie) {
            case I_FOLLOW -> follow(me, other);
            case FOLLOWS_ME -> follow(other, me);
            case I_ASKED -> {
                setVisibility(other, "PRIVATE");
                follow(me, other);
            }
            case ASKED_ME -> {
                setVisibility(me, "PRIVATE");
                follow(other, me);
            }
            case I_BLOCKED -> block(me, other);
            case BLOCKED_ME -> block(other, me);
        }
    }

    private Set<Tie> tiesTo(Account other) {
        Map<Tie, Long> rows = Map.of(
                Tie.I_FOLLOW, follows(me.id(), other.id()),
                Tie.FOLLOWS_ME, follows(other.id(), me.id()),
                Tie.I_ASKED, requests(me.id(), other.id()),
                Tie.ASKED_ME, requests(other.id(), me.id()),
                Tie.I_BLOCKED, blocks(me.id(), other.id()),
                Tie.BLOCKED_ME, blocks(other.id(), me.id()));
        EnumSet<Tie> ties = EnumSet.allOf(Tie.class);
        ties.removeIf(tie -> rows.get(tie) == 0);
        return ties;
    }

    private static Set<Tie> tiesAfter(PeopleAction action, Relation relation, String answer) {
        EnumSet<Tie> ties = EnumSet.noneOf(Tie.class);
        ties.addAll(relation.ties);
        if (answer.equals(REFUSED)) {
            return ties;
        }
        switch (action) {
            case FOLLOW -> ties.add(answer.equals("FollowUserResponse") ? Tie.I_FOLLOW : Tie.I_ASKED);
            case UNFOLLOW -> ties.remove(Tie.I_FOLLOW);
            case REMOVE_FOLLOWER -> ties.remove(Tie.FOLLOWS_ME);
            case BLOCK -> {
                ties.retainAll(Set.of(Tie.BLOCKED_ME));
                ties.add(Tie.I_BLOCKED);
            }
            case UNBLOCK -> ties.remove(Tie.I_BLOCKED);
        }
        return ties;
    }

    private Long requestThatIsNotMine(RequestAction action, NotMine reason) {
        Account other = account("people-other");
        boolean iAsked = action == RequestAction.CANCEL;
        return switch (reason) {
            case ENDED_BY_THE_OTHER_PERSON -> {
                Long requestId = iAsked ? request(me, other) : request(other, me);
                Map<String, Object> ended = iAsked ? decline(other, requestId) : cancel(other, requestId);
                assertThat(ended.get("__typename"))
                        .isEqualTo(iAsked ? "DeclineFollowRequestResponse" : "CancelFollowRequestResponse");
                yield requestId;
            }
            case REMOVED_BY_A_BLOCK -> {
                Long requestId = iAsked ? request(me, other) : request(other, me);
                assertThat(block(other, me)).isEqualTo("BlockUserResponse");
                yield requestId;
            }
            case FOR_THE_OTHER_PERSON_TO_ANSWER -> iAsked ? request(other, me) : request(me, other);
            case BETWEEN_TWO_OTHERS -> request(other, account("people-third"));
        };
    }

    private Long request(Account requester, Account target) {
        setVisibility(target, "PRIVATE");
        assertThat(follow(requester, target)).isEqualTo("FollowRequestSentResponse");
        return requestId(requester.id(), target.id());
    }

    private long allRequests() {
        return jdbcTemplate.queryForObject("select count(*) from follow_request", Long.class);
    }

    private Map<String, Object> answer(RequestAction action, Long requestId) {
        return extensionsWithoutReference(mutation(
                me,
                "%s(input: { requestId: %s })".formatted(action.mutation, requestId),
                "... on RefusedError { message reference }"));
    }

    private Map<String, Object> answer(PeopleAction action, Account other) {
        return mutation(
                me,
                "%s(input: { userId: %s })".formatted(action.mutation, other.id()),
                action.selection + " ... on RefusedError { message reference }");
    }

    private Map<String, Object> answerApartFromTheId(PeopleAction action, Account other) {
        Map<String, Object> answer = extensionsWithoutReference(answer(action, other));
        answer.computeIfPresent(
                "userId", (_, userId) -> userId.equals(String.valueOf(other.id())) ? "the id that was sent" : userId);
        return answer;
    }
}
