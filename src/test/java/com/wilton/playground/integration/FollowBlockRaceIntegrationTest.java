package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.UserPairLock;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

        assertThat(answer).isEqualTo(REFUSED);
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

        assertThat(answer).isEqualTo(REFUSED);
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
    void bothFollowAtOnce_twoFollows() throws Exception {
        String answer = waiterBehind(
                "follow", () -> followService.followUser(owner.id(), other.principal()), () -> follow(owner, other));

        assertThat(answer).isEqualTo("FollowUserResponse");
        assertThat(follows(other.id(), owner.id())).isOne();
        assertThat(follows(owner.id(), other.id())).isOne();
    }

    @Test
    void bothBlockAtOnce_twoBlocks() throws Exception {
        String answer = waiterBehind(
                "block", () -> followService.blockUser(owner.id(), other.principal()), () -> block(owner, other));

        assertThat(answer).isEqualTo("BlockUserResponse");
        assertThat(blocks(other.id(), owner.id())).isOne();
        assertThat(blocks(owner.id(), other.id())).isOne();
    }

    @Test
    void blockHolds_approveWaits_refused_noFollow() throws Exception {
        Long requestId = pendingRequest();

        Map<String, Object> answer = waiterBehind(
                "block", () -> followService.blockUser(owner.id(), other.principal()), () -> approve(owner, requestId));

        assertUnknownRequest(answer);
        assertThat(follows(other.id(), owner.id())).isZero();
    }

    @Test
    void lockAll_takesTheKeysInHashOrder_whateverTheOrderGiven() throws Exception {
        Map<Long, Long> keyByOther = new HashMap<>();
        for (int i = 0; i < 100; i++) {
            Long otherId = nativeId();
            keyByOther.put(otherId, pairKey(owner.id(), otherId));
        }
        List<Long> byKeyDescending = keyByOther.keySet().stream()
                .sorted(Comparator.comparing(keyByOther::get).reversed())
                .toList();
        Long highest = byKeyDescending.getFirst();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbcTemplate,
                        "highest pair",
                        () -> userPairLock.lock(owner.id(), highest))) {
            gate.hold();
            Future<?> all = pool.submit(
                    () -> transaction.executeWithoutResult(_ -> userPairLock.lockAll(owner.id(), byKeyDescending)));
            gate.awaitWaiters(1);
            assertThat(jdbcTemplate.queryForObject(
                            "select count(*) from pg_locks held join pg_locks waiting on waiting.pid = held.pid"
                                    + " where waiting.locktype = 'advisory' and not waiting.granted"
                                    + " and held.locktype = 'advisory' and held.granted",
                            Long.class))
                    .as("waiting on the highest key, the waiter already holds every lower one")
                    .isEqualTo(99);
            gate.release();
            all.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Test
    void approveOfARequesterWhoAlreadyFollows_succeeds_oneFollow_noApprovalNotification() {
        assertThat(follow(other, owner)).isEqualTo("FollowUserResponse");
        Long requestId = insertRequest(other.id(), owner.id(), Instant.now());

        assertThat(approve(owner, requestId).get("__typename")).isEqualTo("ApproveFollowRequestResponse");
        awaitEventPublicationsDrained();

        assertThat(follows(other.id(), owner.id())).isOne();
        assertThat(requests(other.id(), owner.id())).isZero();
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from notification where template = 'FOLLOW_REQUEST_APPROVED' and user_id = ?",
                        Long.class,
                        other.id()))
                .isZero();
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
    void approveHolds_cancelWaits_refused_followStays() throws Exception {
        Long requestId = pendingRequest();

        Map<String, Object> answer = waiterBehind(
                "approve",
                () -> followRequestService.approve(requestId, owner.principal()),
                () -> cancel(other, requestId));

        assertUnknownRequest(answer);
        assertThat(follows(other.id(), owner.id())).isOne();
    }

    @Test
    void approveHolds_declineWaits_refused() throws Exception {
        Long requestId = pendingRequest();

        Map<String, Object> answer = waiterBehind(
                "approve",
                () -> followRequestService.approve(requestId, owner.principal()),
                () -> decline(owner, requestId));

        assertUnknownRequest(answer);
        assertThat(follows(other.id(), owner.id())).isOne();
    }

    @Test
    void declineHolds_approveWaits_refused_noFollow() throws Exception {
        Long requestId = pendingRequest();

        Map<String, Object> answer = waiterBehind(
                "decline",
                () -> followRequestService.decline(requestId, owner.principal()),
                () -> approve(owner, requestId));

        assertUnknownRequest(answer);
        assertThat(follows(other.id(), owner.id())).isZero();
        assertThat(requests(other.id(), owner.id())).isZero();
    }

    @Test
    void cancelHolds_approveWaits_refused_noFollow() throws Exception {
        Long requestId = pendingRequest();

        Map<String, Object> answer = waiterBehind(
                "cancel",
                () -> followRequestService.cancel(requestId, other.principal()),
                () -> approve(owner, requestId));

        assertUnknownRequest(answer);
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
        Long requestId = insertRequest(other.id(), owner.id(), Instant.now());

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

        assertThat(answer.equals(Map.of(
                        "__typename",
                        "RemoveFollowerResponse",
                        "userId",
                        other.id().toString())))
                .as("the second remove answers as one arriving after the first")
                .isTrue();
        assertThat(follows(other.id(), owner.id())).isZero();
    }

    @Test
    void unblockHolds_secondUnblockWaits_bothWork() throws Exception {
        assertThat(block(owner, other)).isEqualTo("BlockUserResponse");

        Map<String, Object> answer = waiterBehind(
                "unblock", () -> followService.unblockUser(other.id(), owner.principal()), () -> unblock(owner, other));

        assertThat(answer.get("__typename")).isEqualTo("UnblockUserResponse");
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
    void visibilitySaveHolds_otherPreferenceSaveWaits_bothKept() throws Exception {
        UpdateUserPreferencesRequest toPrivate = new UpdateUserPreferencesRequest();
        toPrivate.setProfileVisibility(ArgumentValue.ofNullable(ProfileVisibility.PRIVATE));

        String answer = waiterBehind(
                "visibility save",
                () -> {
                    userPreferencesService.updatePreferences(owner.id(), toPrivate);
                    userPreferencesRepository.flush();
                },
                () -> hideGameHistory(owner));

        assertThat(answer).isEqualTo("UpdateUserPreferencesResponse");
        assertThat(preferencesOf(owner)).isEqualTo(Map.of("profile_visibility", "PRIVATE", "show_game_history", false));
    }

    @Test
    void preferenceSaveHolds_switchToPrivateWaits_noRequestLeftOnAPublicAccount() throws Exception {
        UpdateUserPreferencesRequest hideGameHistory = new UpdateUserPreferencesRequest();
        hideGameHistory.setShowGameHistory(ArgumentValue.ofNullable(false));

        String answer = waiterBehind(
                "preference save", () -> userPreferencesService.updatePreferences(owner.id(), hideGameHistory), () -> {
                    setVisibility(owner, "PRIVATE");
                    return follow(other, owner);
                });

        assertThat(answer).isEqualTo("FollowRequestSentResponse");
        assertThat(preferencesOf(owner)).isEqualTo(Map.of("profile_visibility", "PRIVATE", "show_game_history", false));
        assertThat(requests(other.id(), owner.id())).isOne();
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

    private static String hideGameHistory(Account account) {
        return (String) mutation(
                        account,
                        "updateUserPreferences(input: { showGameHistory: false })",
                        "... on UpdateUserPreferencesResponse { preferences { showGameHistory } }")
                .get("__typename");
    }

    private Map<String, Object> preferencesOf(Account account) {
        return jdbcTemplate.queryForMap(
                "select profile_visibility, show_game_history from user_preferences where user_id = ?", account.id());
    }

    private Long pairKey(Long userId, Long otherUserId) {
        return jdbcTemplate.queryForObject(
                "select hashtextextended(?, 0)",
                Long.class,
                "user-pair:" + Math.min(userId, otherUserId) + ":" + Math.max(userId, otherUserId));
    }

    private List<String> namesOf(Account account) {
        return jdbcTemplate.queryForList(
                "select username from playground_user where id = ? and username is not null",
                String.class,
                account.id());
    }

    private static void assertUnknownRequest(Map<String, Object> answer) {
        assertThat(answer).isEqualTo(Map.of("__typename", REFUSED, "message", "This can't be done now"));
    }
}
