package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.UserPairLock;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(OutputCaptureExtension.class)
class FollowBlockRaceIntegrationTest extends AbstractFollowIntegrationTest {

    private static final long WAITER_SECONDS = 10;
    private static final Pattern LOG_LINE = Pattern.compile("\\[uid:[^\\]]*\\] (\\S+) - (.*)$");

    @Autowired
    private FollowService followService;

    @Autowired
    private FollowRequestService followRequestService;

    @Autowired
    private UserPreferencesService userPreferencesService;

    @Autowired
    private UserPreferencesRepository userPreferencesRepository;

    @Autowired
    private UserPairLock userPairLock;

    @Autowired
    private LoggingSystem loggingSystem;

    private Account owner;
    private Account other;

    @BeforeEach
    void provisionAccounts() {
        owner = account("fbr-owner");
        other = account("fbr-other");
    }

    @Test
    void pairLock_samePairWaits_otherPairDoesNot() throws Exception {
        Account third = account("fbr-third");
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "pair lock",
                        () -> userPairLock.lock(owner.id(), other.id()))) {
            gate.hold();
            pool.submit(() -> transaction.executeWithoutResult(_ -> userPairLock.lock(owner.id(), third.id())))
                    .get(WAITER_SECONDS, TimeUnit.SECONDS);
            Future<?> samePair =
                    pool.submit(() -> transaction.executeWithoutResult(_ -> userPairLock.lock(other.id(), owner.id())));
            gate.awaitWaiters(1);
            assertThat(samePair.isDone())
                    .as("the same pair in either order waits")
                    .isFalse();
            gate.release();
            samePair.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Test
    void blockHolds_publicFollowWaits_refused_noFollow() throws Exception {
        String answer = waiterBehind(
                "block", () -> followService.blockUser(other.id(), owner.principal()), () -> follow(other, owner));

        assertThat(answer).isEqualTo("UserBlockedError");
        assertThat(follows(other.id(), owner.id())).isZero();
    }

    @Test
    void publicFollowHolds_blockWaits_followDeleted() throws Exception {
        String answer = waiterBehind(
                "public follow",
                () -> followService.followUser(owner.id(), other.principal()),
                () -> block(owner, other));

        assertThat(answer).isEqualTo("BlockUserResponse");
        assertThat(follows(other.id(), owner.id())).isZero();
        assertThat(blocks(owner.id(), other.id())).isOne();
    }

    @Test
    void blockHolds_privateFollowWaits_refused_noRequest() throws Exception {
        setVisibility(owner, "PRIVATE");

        String answer = waiterBehind(
                "block", () -> followService.blockUser(other.id(), owner.principal()), () -> follow(other, owner));

        assertThat(answer).isEqualTo("UserBlockedError");
        assertThat(requests(other.id(), owner.id())).isZero();
    }

    @Test
    void privateRequestHolds_blockWaits_requestDeleted() throws Exception {
        setVisibility(owner, "PRIVATE");

        String answer = waiterBehind(
                "private request",
                () -> followService.followUser(owner.id(), other.principal()),
                () -> block(owner, other));

        assertThat(answer).isEqualTo("BlockUserResponse");
        assertThat(requests(other.id(), owner.id())).isZero();
        assertThat(follows(other.id(), owner.id())).isZero();
    }

    @Test
    void blockHolds_approveWaits_notFound_noFollow() throws Exception {
        Long requestId = pendingRequest();

        Map<String, Object> answer = waiterBehind(
                "block", () -> followService.blockUser(owner.id(), other.principal()), () -> approve(owner, requestId));

        assertUnknownRequest(answer, requestId);
        assertThat(follows(other.id(), owner.id())).isZero();
    }

    @Test
    void approveHolds_blockWaits_followDeleted() throws Exception {
        Long requestId = pendingRequest();

        String answer = waiterBehind(
                "approve", () -> followRequestService.approve(requestId, owner.principal()), () -> block(other, owner));

        assertThat(answer).isEqualTo("BlockUserResponse");
        assertThat(follows(other.id(), owner.id())).isZero();
        assertThat(requests(other.id(), owner.id())).isZero();
    }

    @Test
    void approveHolds_declineWaits_notFound() throws Exception {
        Long requestId = pendingRequest();

        Map<String, Object> answer = waiterBehind(
                "approve",
                () -> followRequestService.approve(requestId, owner.principal()),
                () -> decline(owner, requestId));

        assertUnknownRequest(answer, requestId);
        assertThat(follows(other.id(), owner.id())).isOne();
    }

    @Test
    void declineHolds_approveWaits_notFound_noFollow() throws Exception {
        Long requestId = pendingRequest();

        Map<String, Object> answer = waiterBehind(
                "decline",
                () -> followRequestService.decline(requestId, owner.principal()),
                () -> approve(owner, requestId));

        assertUnknownRequest(answer, requestId);
        assertThat(follows(other.id(), owner.id())).isZero();
        assertThat(requests(other.id(), owner.id())).isZero();
    }

    @Test
    void cancelHolds_approveWaits_notFound_noFollow() throws Exception {
        Long requestId = pendingRequest();

        Map<String, Object> answer = waiterBehind(
                "cancel",
                () -> followRequestService.cancel(requestId, other.principal()),
                () -> approve(owner, requestId));

        assertUnknownRequest(answer, requestId);
        assertThat(follows(other.id(), owner.id())).isZero();
        assertThat(requests(other.id(), owner.id())).isZero();
    }

    @Test
    void approveHolds_unfollowWaits_unfollowed() throws Exception {
        Long requestId = pendingRequest();

        Map<String, Object> answer = waiterBehind(
                "approve",
                () -> followRequestService.approve(requestId, owner.principal()),
                () -> unfollow(other, owner));

        assertThat(answer).isEqualTo(Map.of("__typename", "UnfollowUserResponse", "wasMutualFollow", false));
        assertThat(follows(other.id(), owner.id())).isZero();
    }

    @Test
    void unfollowHolds_approveOfALeftoverRequestWaits_followsAgain() throws Exception {
        assertThat(follow(other, owner)).isEqualTo("FollowUserResponse");
        Long requestId = nativeId();
        jdbcTemplate.update(
                "insert into follow_request (id, requester_id, target_id, created_date) values (?, ?, ?, now())",
                requestId,
                other.id(),
                owner.id());

        Map<String, Object> answer = waiterBehind(
                "unfollow",
                () -> followService.unfollowUser(owner.id(), other.principal()),
                () -> approve(owner, requestId));

        assertThat(answer.get("__typename")).isEqualTo("ApproveFollowRequestResponse");
        assertThat(follows(other.id(), owner.id())).isOne();
        assertThat(requests(other.id(), owner.id())).isZero();
    }

    @Test
    void unfollowHolds_secondUnfollowWaits_notFollowing() throws Exception {
        assertThat(follow(other, owner)).isEqualTo("FollowUserResponse");

        Map<String, Object> answer = waiterBehind(
                "unfollow",
                () -> followService.unfollowUser(owner.id(), other.principal()),
                () -> unfollow(other, owner));

        assertThat(answer).isEqualTo(Map.of("__typename", "UnfollowUserResponse", "wasMutualFollow", false));
        assertThat(follows(other.id(), owner.id())).isZero();
    }

    @Test
    void removeFollowerHolds_secondRemoveWaits_removed() throws Exception {
        assertThat(follow(other, owner)).isEqualTo("FollowUserResponse");

        Map<String, Object> answer = waiterBehind(
                "remove follower",
                () -> followService.removeFollower(other.id(), owner.principal()),
                () -> removeFollower(owner, other));

        assertThat(answer)
                .isEqualTo(Map.of(
                        "__typename",
                        "RemoveFollowerResponse",
                        "userId",
                        other.id().toString()));
        assertThat(follows(other.id(), owner.id())).isZero();
    }

    @Test
    void unblockHolds_secondUnblockWaits_blockNotFound() throws Exception {
        assertThat(block(owner, other)).isEqualTo("BlockUserResponse");

        Map<String, Object> answer = waiterBehind(
                "unblock", () -> followService.unblockUser(other.id(), owner.principal()), () -> unblock(owner, other));

        assertThat(answer.get("__typename")).isEqualTo("BlockNotFoundError");
        assertThat(blocks(owner.id(), other.id())).isZero();
    }

    @Test
    void visibilityChangeHolds_privateFollowWaits_followsDirectly() throws Exception {
        setVisibility(owner, "PRIVATE");
        UpdateUserPreferencesRequest toPublic = new UpdateUserPreferencesRequest();
        toPublic.setProfileVisibility(ArgumentValue.ofNullable(ProfileVisibility.PUBLIC));

        String answer = waiterBehind(
                "visibility change",
                () -> {
                    userPreferencesService.updatePreferences(owner.id(), toPublic);
                    userPreferencesRepository.flush();
                },
                () -> follow(other, owner));

        assertThat(answer).isEqualTo("FollowUserResponse");
        assertThat(follows(other.id(), owner.id())).isOne();
        assertThat(requests(other.id(), owner.id())).isZero();
    }

    @Test
    void privateFollowHolds_visibilityChangeWaits_bulkApprovesTheRequest() throws Exception {
        setVisibility(owner, "PRIVATE");

        waiterBehind("private request", () -> followService.followUser(owner.id(), other.principal()), () -> {
            setVisibility(owner, "PUBLIC");
            return "switched";
        });

        awaitBulkPublications("COMPLETED", 1);
        assertThat(follows(other.id(), owner.id())).isOne();
        assertThat(requests(other.id(), owner.id())).isZero();
    }

    @Test
    void outputNamesNoIdOrKey(CapturedOutput output) {
        Account declined = account("fbr-declined");
        Account cancelling = account("fbr-cancelling");
        List<Account> accounts = List.of(owner, other, declined, cancelling);
        awaitEventPublicationsDrained();
        loggingSystem.setLogLevel("com.wilton.playground.user", LogLevel.DEBUG);
        loggingSystem.setLogLevel("org.hibernate.SQL", LogLevel.DEBUG);
        String logged;
        try {
            int logStart = output.getAll().length();
            setVisibility(owner, "PRIVATE");
            assertThat(follow(other, owner)).isEqualTo("FollowRequestSentResponse");
            assertThat(approve(owner, requestId(other.id(), owner.id())).get("__typename"))
                    .isEqualTo("ApproveFollowRequestResponse");
            assertThat(follow(declined, owner)).isEqualTo("FollowRequestSentResponse");
            assertThat(decline(owner, requestId(declined.id(), owner.id())).get("__typename"))
                    .isEqualTo("DeclineFollowRequestResponse");
            assertThat(follow(cancelling, owner)).isEqualTo("FollowRequestSentResponse");
            assertThat(cancel(cancelling, requestId(cancelling.id(), owner.id()))
                            .get("__typename"))
                    .isEqualTo("CancelFollowRequestResponse");
            assertThat(follow(cancelling, owner)).isEqualTo("FollowRequestSentResponse");
            setVisibility(owner, "PUBLIC");
            awaitBulkPublications("COMPLETED", 1);
            assertThat(follow(declined, owner)).isEqualTo("FollowUserResponse");
            assertThat(block(owner, other)).isEqualTo("BlockUserResponse");
            awaitEventPublicationsDrained();
            logged = output.getAll().substring(logStart);
        } finally {
            loggingSystem.setLogLevel("com.wilton.playground.user", null);
            loggingSystem.setLogLevel("org.hibernate.SQL", null);
        }

        assertThat(follows(cancelling.id(), owner.id()))
                .as("the bulk approval ran")
                .isOne();
        assertThat(logged.contains("pg_advisory_xact_lock"))
                .as("the pair lock's statement was logged")
                .isTrue();
        assertThat(logged.lines().anyMatch(line -> line.contains("FollowRequestService - ")))
                .as("the request service's debug lines were logged")
                .isTrue();
        assertThat(logged.contains("user-pair"))
                .as("no log line carries the lock key")
                .isFalse();
        assertThat(accounts.stream()
                        .flatMap(account -> namesOf(account).stream())
                        .noneMatch(logged::contains))
                .as("no log line carries a name")
                .isTrue();
        List<Pattern> ids = accounts.stream()
                .map(account -> Pattern.compile("(?<![0-9])" + account.id() + "(?![0-9])"))
                .toList();
        List<String> appMessages = logged.lines()
                .map(LOG_LINE::matcher)
                .filter(Matcher::find)
                .filter(line -> line.group(1).startsWith("c.w.p."))
                .map(line -> line.group(2))
                .toList();
        assertThat(appMessages.stream()
                        .noneMatch(message ->
                                ids.stream().anyMatch(id -> id.matcher(message).find())))
                .as("no application log message carries an account id")
                .isTrue();
    }

    private Long pendingRequest() {
        setVisibility(owner, "PRIVATE");
        assertThat(follow(other, owner)).isEqualTo("FollowRequestSentResponse");
        return requestId(other.id(), owner.id());
    }

    private static Map<String, Object> unfollow(Account follower, Account target) {
        return mutation(
                follower,
                "unfollowUser(input: { userId: %s })".formatted(target.id()),
                "... on UnfollowUserResponse { wasMutualFollow }");
    }

    private static Map<String, Object> removeFollower(Account target, Account follower) {
        return mutation(
                target,
                "removeFollower(input: { userId: %s })".formatted(follower.id()),
                "... on RemoveFollowerResponse { userId }");
    }

    private static Map<String, Object> unblock(Account blocker, Account blocked) {
        return mutation(blocker, "unblockUser(input: { userId: %s })".formatted(blocked.id()), "");
    }

    private List<String> namesOf(Account account) {
        return jdbcTemplate.queryForList(
                "select username from playground_user where id = ? and username is not null",
                String.class,
                account.id());
    }

    private static void assertUnknownRequest(Map<String, Object> answer, Long requestId) {
        assertThat(answer.equals(Map.of(
                        "__typename",
                        NOT_FOUND,
                        "message",
                        ResourceNotFoundException.getErrorMessage("FollowRequest", "id", requestId))))
                .as("the answer is the unknown-request answer, word for word")
                .isTrue();
    }

    private <T> T waiterBehind(String label, Runnable holderStep, Callable<T> waiter) throws Exception {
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
