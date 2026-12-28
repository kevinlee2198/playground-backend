package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.awaitility.Awaitility;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

abstract class AbstractFollowIntegrationTest extends AbstractIntegrationTest {

    static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {};
    static final String REFUSED = "RefusedError";
    static final Instant BACKLOG_START = Instant.parse("2026-01-01T00:00:00Z");
    static final String BULK_EVENT = "com.wilton.playground.user.service.impl.dto.AcceptAllFollowRequestsEvent";
    static final long WAITER_SECONDS = 10;

    private static final AtomicLong NEXT_NATIVE_ID = new AtomicLong(900_000_000L);

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    PlatformTransactionManager transactionManager;

    record Account(HttpGraphQlTester tester, Long id) {

        PlaygroundPrincipal principal() {
            return TestConstants.principal(id);
        }
    }

    Account account(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Account(tester, getCurrentUserId(tester));
    }

    static Map<String, Object> mutation(Account caller, String call, String selection) {
        String field = call.substring(0, call.indexOf('('));
        return caller.tester()
                .document("mutation { " + call + " { __typename " + selection + " } }")
                .execute()
                .path(field)
                .entity(MAP)
                .get();
    }

    static String follow(Account follower, Account target) {
        return (String) mutation(follower, "followUser(input: { userId: %s })".formatted(target.id()), "")
                .get("__typename");
    }

    void followEachOther(Account one, Account two) {
        makeMutualFollows(one.tester(), one.id(), two.tester(), two.id());
    }

    static String block(Account blocker, Account blocked) {
        return (String) mutation(blocker, "blockUser(input: { userId: %s })".formatted(blocked.id()), "")
                .get("__typename");
    }

    static Map<String, Object> approve(Account target, Long requestId) {
        return mutation(
                target,
                "approveFollowRequest(input: { requestId: %s })".formatted(requestId),
                "... on Error { message }");
    }

    static Map<String, Object> decline(Account target, Long requestId) {
        return mutation(
                target,
                "declineFollowRequest(input: { requestId: %s })".formatted(requestId),
                "... on Error { message }");
    }

    static Map<String, Object> cancel(Account requester, Long requestId) {
        return mutation(
                requester,
                "cancelFollowRequest(input: { requestId: %s })".formatted(requestId),
                "... on Error { message }");
    }

    static void setVisibility(Account account, String visibility) {
        Map<String, Object> updated = mutation(
                account,
                "updateUserPreferences(input: { profileVisibility: %s })".formatted(visibility),
                "... on UpdateUserPreferencesResponse { preferences { profileVisibility } }");
        assertThat(updated.get("__typename")).isEqualTo("UpdateUserPreferencesResponse");
    }

    static Long nativeId() {
        return NEXT_NATIVE_ID.incrementAndGet();
    }

    long follows(Long followerId, Long followingId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from follow where follower_id = ? and following_id = ?",
                Long.class,
                followerId,
                followingId);
    }

    long followersOf(Long followingId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from follow where following_id = ?", Long.class, followingId);
    }

    long requests(Long requesterId, Long targetId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from follow_request where requester_id = ? and target_id = ?",
                Long.class,
                requesterId,
                targetId);
    }

    long pendingFor(Long targetId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from follow_request where target_id = ?", Long.class, targetId);
    }

    Long requestId(Long requesterId, Long targetId) {
        return jdbcTemplate.queryForObject(
                "select id from follow_request where requester_id = ? and target_id = ?",
                Long.class,
                requesterId,
                targetId);
    }

    long blocks(Long blockerId, Long blockedId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from user_block where blocker_id = ? and blocked_id = ?",
                Long.class,
                blockerId,
                blockedId);
    }

    void setVisibilityDirectly(Account account, String visibility) {
        jdbcTemplate.update(
                "update user_preferences set profile_visibility = ? where user_id = ?", visibility, account.id());
    }

    List<Long> insertBacklog(Long targetId, int size) {
        List<Instant> createdDates = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            createdDates.add(BACKLOG_START.plusSeconds(i));
        }
        return insertBacklog(targetId, createdDates);
    }

    List<Long> insertBacklog(Long targetId, List<Instant> createdDates) {
        List<Long> requesterIds = new ArrayList<>();
        for (Instant createdDate : createdDates) {
            Long requesterId = nativeId();
            jdbcTemplate.update(
                    "insert into playground_user (id, keycloak_sub, username, first_name, last_name, locale)"
                            + " values (?, ?, ?, 'Backlog', 'Requester', 'en')",
                    requesterId,
                    "backlog-sub-" + requesterId,
                    "backlog" + requesterId);
            insertRequest(requesterId, targetId, createdDate);
            requesterIds.add(requesterId);
        }
        return requesterIds;
    }

    Long insertRequest(Long requesterId, Long targetId, Instant createdDate) {
        Long requestId = nativeId();
        jdbcTemplate.update(
                "insert into follow_request (id, requester_id, target_id, created_date) values (?, ?, ?, ?)",
                requestId,
                requesterId,
                targetId,
                Timestamp.from(createdDate));
        return requestId;
    }

    List<String> bulkPublicationStatuses() {
        return jdbcTemplate.queryForList(
                "select status from event_publication where event_type = ?", String.class, BULK_EVENT);
    }

    void awaitBulkApprovalDone() {
        awaitBulkPublications();
    }

    void awaitBulkApprovalFailed() {
        awaitBulkPublications("FAILED");
    }

    private void awaitBulkPublications(String... statuses) {
        Awaitility.await()
                .atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(50))
                .until(() -> bulkPublicationStatuses().equals(List.of(statuses)));
    }

    <T> T waiterBehind(String label, Runnable holderStep, Callable<T> waiter) throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(transactionManager, jdbcTemplate, label, holderStep)) {
            gate.hold();
            Future<T> answer = pool.submit(waiter);
            gate.awaitWaiters(1);
            gate.release();
            return answer.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }
    }
}
