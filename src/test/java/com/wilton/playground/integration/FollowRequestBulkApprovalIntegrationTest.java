package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.UserPairLock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;

class FollowRequestBulkApprovalIntegrationTest extends AbstractFollowIntegrationTest {

    @Autowired
    private FollowRequestService followRequestService;

    @Autowired
    private FollowService followService;

    @Autowired
    private UserPairLock userPairLock;

    private Account owner;

    @BeforeEach
    void provisionOwner() {
        owner = account("fba-owner");
        setVisibility(owner, "PRIVATE");
    }

    @Test
    void moreThanOneChunk_allApproved_noneLeft() {
        List<Instant> createdDates = new ArrayList<>();
        for (int i = 0; i < 250; i++) {
            createdDates.add(BACKLOG_START.plusSeconds(i < 60 ? i : i < 180 ? 60 : i));
        }
        List<Long> requesters = insertBacklog(owner.id(), createdDates);

        setVisibility(owner, "PUBLIC");
        awaitBulkPublications("COMPLETED", 1);

        assertThat(followersOf(owner.id())).isEqualTo(250);
        assertThat(requesters.stream().allMatch(requester -> follows(requester, owner.id()) == 1))
                .as("every requester follows once, ties across the chunk boundary included")
                .isTrue();
        assertThat(pendingFor(owner.id())).isZero();
        assertThat(jdbcTemplate.queryForObject(
                        "select count(distinct xmin::text) from follow where following_id = ?", Long.class, owner.id()))
                .as("one transaction per chunk of 100")
                .isEqualTo(3);
    }

    @Test
    void blockHolds_bulkWaits_othersFollowed_blockedOneNot() throws Exception {
        List<Long> requesters = insertBacklog(owner.id(), 2);
        setVisibilityDirectly(owner, "PUBLIC");

        waiterBehind(
                "block",
                () -> followService.blockUser(owner.id(), TestConstants.principal(requesters.get(0))),
                () -> followRequestService.approveNextChunk(owner.id(), 100));

        assertThat(follows(requesters.get(0), owner.id())).isZero();
        assertThat(follows(requesters.get(1), owner.id())).isOne();
        assertThat(pendingFor(owner.id())).isZero();
    }

    @Test
    void bulkHolds_blockWaits_followDeleted() throws Exception {
        Long requester = insertBacklog(owner.id(), 1).getFirst();
        setVisibilityDirectly(owner, "PUBLIC");

        String answer = waiterBehind(
                "bulk chunk",
                () -> followRequestService.approveNextChunk(owner.id(), 100),
                () -> block(owner, new Account(null, requester)));

        assertThat(answer).isEqualTo("BlockUserResponse");
        assertThat(follows(requester, owner.id())).isZero();
        assertThat(pendingFor(owner.id())).isZero();
    }

    @Test
    void bulkHolds_cancelWaits_cancelNotFound_requesterFollows() throws Exception {
        Account canceller = account("fba-canceller");
        assertThat(follow(canceller, owner)).isEqualTo("FollowRequestSentResponse");
        Long requestId = requestId(canceller.id(), owner.id());
        setVisibilityDirectly(owner, "PUBLIC");

        Map<String, Object> answer = waiterBehind(
                "bulk chunk",
                () -> followRequestService.approveNextChunk(owner.id(), 100),
                () -> cancel(canceller, requestId));

        assertThat(answer.get("__typename")).isEqualTo(NOT_FOUND);
        assertThat(follows(canceller.id(), owner.id())).isOne();
    }

    @Test
    void requestThatCannotBeApproved_loopStillEnds() throws Exception {
        List<Long> requesters = insertBacklog(owner.id(), 150);
        for (Long requester : requesters.subList(0, 100)) {
            jdbcTemplate.update(
                    "insert into follow (id, follower_id, following_id, created_date) values (?, ?, ?, now())",
                    nativeId(),
                    requester,
                    owner.id());
        }
        Long cancelled = requesters.get(129);

        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "pair lock",
                () -> userPairLock.lock(owner.id(), requesters.get(119)))) {
            gate.hold();
            setVisibility(owner, "PUBLIC");
            gate.awaitWaiters(1);
            jdbcTemplate.update(
                    "delete from follow_request where requester_id = ? and target_id = ?", cancelled, owner.id());
        }
        awaitBulkPublications("COMPLETED", 1);

        assertThat(pendingFor(owner.id())).isZero();
        assertThat(followersOf(owner.id())).isEqualTo(149);
        assertThat(follows(cancelled, owner.id())).isZero();
    }

    @Test
    void requestGoneBetweenReadAndClaim_fullChunkReadGoesOn_othersApproved_noneLeft() throws Exception {
        List<Long> requesters = insertBacklog(owner.id(), 150);
        Long cancelled = requesters.get(10);

        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "first chunk's pair",
                () -> userPairLock.lock(owner.id(), requesters.get(50)))) {
            gate.hold();
            setVisibility(owner, "PUBLIC");
            gate.awaitWaiterOn("pg_advisory_xact_lock");
            assertThat(jdbcTemplate.update(
                            "delete from follow_request where requester_id = ? and target_id = ?",
                            cancelled,
                            owner.id()))
                    .isOne();
        }
        awaitBulkPublications("COMPLETED", 1);

        assertThat(follows(cancelled, owner.id())).isZero();
        assertThat(followersOf(owner.id())).isEqualTo(149);
        assertThat(pendingFor(owner.id())).isZero();
    }

    @Test
    void ownerGoesPrivateMidBulk_newRequestAndRemainingBacklogStayPending() throws Exception {
        List<Long> requesters = insertBacklog(owner.id(), 250);
        Account late = account("fba-late");

        try (GameRowLockGate gate = secondChunkGate(requesters)) {
            gate.hold();
            setVisibility(owner, "PUBLIC");
            gate.awaitWaiters(1);
            setVisibility(owner, "PRIVATE");
            assertThat(follow(late, owner)).isEqualTo("FollowRequestSentResponse");
        }
        awaitBulkPublications("COMPLETED", 1);

        assertThat(followersOf(owner.id())).isEqualTo(100);
        assertThat(pendingFor(owner.id())).isEqualTo(151);
        assertThat(requests(late.id(), owner.id())).isOne();
    }

    @Test
    void privateThenPublicAgainMidBulk_requestFromThePrivateWindowApproved_noneLeft() throws Exception {
        List<Long> requesters = insertBacklog(owner.id(), 250);
        Account late = account("fba-late");

        try (GameRowLockGate gate = secondChunkGate(requesters)) {
            gate.hold();
            setVisibility(owner, "PUBLIC");
            gate.awaitWaiters(1);
            setVisibility(owner, "PRIVATE");
            assertThat(follow(late, owner)).isEqualTo("FollowRequestSentResponse");
            setVisibility(owner, "PUBLIC");
            gate.awaitWaiters(2);
        }
        awaitBulkPublications("COMPLETED", 2);

        assertThat(pendingFor(owner.id())).isZero();
        assertThat(followersOf(owner.id())).isEqualTo(251);
        assertThat(follows(late.id(), owner.id())).isOne();
    }

    @Test
    void followWhileBulkRunsOnAPublicAccount_followsDirectly_noRequest() throws Exception {
        List<Long> requesters = insertBacklog(owner.id(), 250);
        Account direct = account("fba-direct");

        try (GameRowLockGate gate = secondChunkGate(requesters)) {
            gate.hold();
            setVisibility(owner, "PUBLIC");
            gate.awaitWaiters(1);
            assertThat(follow(direct, owner)).isEqualTo("FollowUserResponse");
            assertThat(requests(direct.id(), owner.id())).isZero();
        }
        awaitBulkPublications("COMPLETED", 1);

        assertThat(followersOf(owner.id())).isEqualTo(251);
        assertThat(pendingFor(owner.id())).isZero();
    }

    @Test
    void followsApprovedInOneChunk_shareOneDate_pagesOfOneWalkEachFollowerOnce_forwardAndBackward() {
        List<Long> requesters = insertBacklog(owner.id(), 4);
        setVisibility(owner, "PUBLIC");
        awaitBulkPublications("COMPLETED", 1);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(distinct created_date) from follow where following_id = ?",
                        Long.class,
                        owner.id()))
                .as("one chunk writes one created_date")
                .isOne();
        Map<String, String> labels = new HashMap<>();
        for (int i = 0; i < requesters.size(); i++) {
            labels.put(String.valueOf(requesters.get(i)), "r" + i);
        }
        List<String> newestFirst = jdbcTemplate
                .queryForList(
                        "select follower_id from follow where following_id = ? order by id desc",
                        Long.class,
                        owner.id())
                .stream()
                .map(id -> labels.get(String.valueOf(id)))
                .toList();

        List<String> forward = new ArrayList<>();
        FollowersPage page = followersPage("first: 1", labels);
        forward.add(page.label());
        for (int pages = 0; page.hasNextPage() && pages < 10; pages++) {
            page = followersPage("first: 1, after: \"%s\"".formatted(page.cursor()), labels);
            forward.add(page.label());
        }
        List<String> backward = new ArrayList<>();
        do {
            page = followersPage("last: 1, before: \"%s\"".formatted(page.cursor()), labels);
            backward.add(page.label());
        } while (page.hasPreviousPage() && backward.size() < 10);

        assertThat(forward).as("forward, newest first, ties by id").isEqualTo(newestFirst);
        assertThat(backward)
                .as("backward from the oldest")
                .isEqualTo(newestFirst.subList(0, 3).reversed());
    }

    private record FollowersPage(String label, String cursor, boolean hasNextPage, boolean hasPreviousPage) {}

    private FollowersPage followersPage(String window, Map<String, String> labels) {
        GraphQlTester.Response response =
                owner.tester().document("""
                        query {
                          user(input: { id: %d }) {
                            followers(%s) {
                              edges { cursor node { follower { id } } }
                              pageInfo { hasNextPage hasPreviousPage }
                            }
                          }
                        }
                        """.formatted(owner.id(), window)).execute();
        response.errors().verify();
        List<String> ids = response.path("user.followers.edges[*].node.follower.id")
                .entityList(String.class)
                .get();
        assertThat(ids.size()).as("followers on a page of one").isOne();
        return new FollowersPage(
                labels.getOrDefault(ids.getFirst(), "someone else"),
                response.path("user.followers.edges[0].cursor")
                        .entity(String.class)
                        .get(),
                response.path("user.followers.pageInfo.hasNextPage")
                        .entity(Boolean.class)
                        .get(),
                response.path("user.followers.pageInfo.hasPreviousPage")
                        .entity(Boolean.class)
                        .get());
    }

    private GameRowLockGate secondChunkGate(List<Long> requesters) {
        return GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "second chunk's pair",
                () -> userPairLock.lock(owner.id(), requesters.get(149)));
    }
}
