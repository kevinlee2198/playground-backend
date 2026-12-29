package com.wilton.playground.user.controller.dto;

import static com.wilton.playground.common.test.TestConstants.principal;
import static com.wilton.playground.user.service.impl.TestPersonDisplayConfiguration.personDisplayWithKey;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.UserBlock;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.service.BlockedUserContextImpl;
import com.wilton.playground.user.service.PersonDisplay;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class HiddenUsersTest {

    private static final String KEY_32 = "unit-test-only-hidden-users-key-0123456789";
    private static final String OTHER_KEY_32 = "unit-test-only-other-hidden-users-key-0123456789";
    private static final String HANDLE_PATTERN = "^[A-Za-z0-9_-]{22}$";
    private static final Long VIEWER_ID = 1L;
    private static final Long OTHER_VIEWER_ID = 2L;
    private static final Long GAME_ID = 500L;
    private static final Long OTHER_GAME_ID = 501L;
    private static final Long A_ID = 10L;
    private static final Long B_ID = 11L;
    private static final Long X_ID = 20L;
    private static final Long Y_ID = 21L;

    @Mock
    private UserBlockRepository userBlockRepository;

    private PersonDisplay personDisplay;
    private HiddenUsers hiddenUsers;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        personDisplay = personDisplayWithKey(KEY_32);
        hiddenUsers = new HiddenUsers(personDisplay);
    }

    @Nested
    class Hides {

        @Test
        void blockedEitherWay_hidden() {
            BlockedUserContext context = contextOf(VIEWER_ID, block(VIEWER_ID, X_ID), block(Y_ID, VIEWER_ID));

            assertThat(PersonDisplay.hides(X_ID, context)).isTrue();
            assertThat(PersonDisplay.hides(Y_ID, context)).isTrue();
            assertThat(PersonDisplay.hides(A_ID, context)).isFalse();
        }

        @Test
        void nullContext_hidesNoOne() {
            UserGraphQLDto x = user(X_ID);

            assertThat(PersonDisplay.hides(X_ID, null)).isFalse();
            assertThat(PersonDisplay.shown(List.of(X_ID, A_ID), null)).containsExactly(X_ID, A_ID);
            assertThat(hiddenUsers.onGame(x, GAME_ID, null, null)).isSameAs(x);
            assertThat(hiddenUsers.playersOnGame(List.of(x), GAME_ID, null, null))
                    .singleElement()
                    .isSameAs(x);
        }

        @Test
        void shown_keepsOrder_dropsHidden() {
            BlockedUserContext context = contextOf(VIEWER_ID, block(VIEWER_ID, X_ID), block(Y_ID, VIEWER_ID));

            assertThat(PersonDisplay.shown(List.of(B_ID, X_ID, A_ID, Y_ID, 5L), context))
                    .containsExactly(B_ID, A_ID, 5L);
        }
    }

    @Nested
    class OnGame {

        @Test
        void notBlocked_returnsTheSameUser() {
            UserGraphQLDto a = user(A_ID);
            BlockedUserContext context = contextOf(VIEWER_ID, block(VIEWER_ID, X_ID));

            assertThat(hiddenUsers.onGame(a, GAME_ID, principal(VIEWER_ID), context))
                    .isSameAs(a);
        }

        @Test
        void blocked_returnsHiddenUserWithTheHandle_only() {
            UserGraphQLDto x = user(X_ID);
            BlockedUserContext context = contextOf(VIEWER_ID, block(VIEWER_ID, X_ID));

            Object entry = hiddenUsers.onGame(x, GAME_ID, principal(VIEWER_ID), context);

            assertThat(entry).isInstanceOf(HiddenUserGraphQLDto.class);
            assertThat(Arrays.stream(HiddenUserGraphQLDto.class.getRecordComponents())
                            .map(RecordComponent::getName))
                    .containsExactly("id");
            String id = ((HiddenUserGraphQLDto) entry).id();
            assertThat(id).matches(HANDLE_PATTERN).isNotEqualTo(String.valueOf(X_ID));
            assertThat(id).isEqualTo(handle(hiddenUsers, VIEWER_ID, GAME_ID, X_ID));
        }

        @Test
        void blocked_withoutGameId_throwsWithTheFixedMessage() {
            UserGraphQLDto x = user(X_ID);
            BlockedUserContext context = contextOf(VIEWER_ID, block(VIEWER_ID, X_ID));

            assertThatNullPointerException()
                    .isThrownBy(() -> hiddenUsers.onGame(x, null, principal(VIEWER_ID), context))
                    .withMessage("gameId");
        }
    }

    @Nested
    class PlayersOnGame {

        @Test
        void visibleInOrder_thenOneHiddenPerBlocked() {
            UserGraphQLDto a = user(A_ID);
            UserGraphQLDto x = user(X_ID);
            UserGraphQLDto b = user(B_ID);
            UserGraphQLDto y = user(Y_ID);
            BlockedUserContext context = contextOf(VIEWER_ID, block(VIEWER_ID, X_ID), block(Y_ID, VIEWER_ID));

            List<Object> players =
                    hiddenUsers.playersOnGame(List.of(a, x, b, y), GAME_ID, principal(VIEWER_ID), context);

            assertThat(players).hasSize(4);
            assertThat(players.get(0)).isSameAs(a);
            assertThat(players.get(1)).isSameAs(b);
            assertThat(players.get(2))
                    .isEqualTo(new HiddenUserGraphQLDto(handle(hiddenUsers, VIEWER_ID, GAME_ID, X_ID)));
            assertThat(players.get(3))
                    .isEqualTo(new HiddenUserGraphQLDto(handle(hiddenUsers, VIEWER_ID, GAME_ID, Y_ID)));
        }

        @Test
        void countIsKept() {
            List<UserGraphQLDto> users = List.of(user(X_ID), user(A_ID), user(Y_ID), user(B_ID));
            BlockedUserContext context =
                    contextOf(VIEWER_ID, block(VIEWER_ID, X_ID), block(Y_ID, VIEWER_ID), block(VIEWER_ID, B_ID));

            List<Object> players = hiddenUsers.playersOnGame(users, GAME_ID, principal(VIEWER_ID), context);

            assertThat(players).hasSize(users.size());
            assertThat(players)
                    .filteredOn(HiddenUserGraphQLDto.class::isInstance)
                    .hasSize(3);
        }

        @Test
        void blocked_withoutGameId_throwsWithTheFixedMessage() {
            List<UserGraphQLDto> users = List.of(user(A_ID), user(X_ID));
            BlockedUserContext context = contextOf(VIEWER_ID, block(VIEWER_ID, X_ID));

            assertThatNullPointerException()
                    .isThrownBy(() -> hiddenUsers.playersOnGame(users, null, principal(VIEWER_ID), context))
                    .withMessage("gameId");
        }
    }

    @Nested
    class Handle {

        @Test
        void stableForOneViewerGameAndAccount_differsWhenAnyOneChanges() {
            String handle = handle(hiddenUsers, VIEWER_ID, GAME_ID, X_ID);

            assertThat(handle(hiddenUsers, VIEWER_ID, GAME_ID, X_ID)).isEqualTo(handle);
            assertThat(handle(hiddenUsers, OTHER_VIEWER_ID, GAME_ID, X_ID)).isNotEqualTo(handle);
            assertThat(handle(hiddenUsers, VIEWER_ID, OTHER_GAME_ID, X_ID)).isNotEqualTo(handle);
            assertThat(handle(hiddenUsers, VIEWER_ID, GAME_ID, Y_ID)).isNotEqualTo(handle);
        }

        @Test
        void twentyTwoBase64urlCharacters_noAccountIdInIt() {
            Long accountId = 987654321L;

            String handle = handle(hiddenUsers, VIEWER_ID, GAME_ID, accountId);

            assertThat(handle).matches(HANDLE_PATTERN).doesNotContain(String.valueOf(accountId));
        }

        @Test
        void matchesAnIndependentHmac_base64urlForEveryAccount() throws Exception {
            long[][] triples = {{1, 500, 20}, {2, 501, 21}, {12, 3, 987654321}};
            for (long[] triple : triples) {
                assertThat(handle(hiddenUsers, triple[0], triple[1], triple[2]))
                        .isEqualTo(expectedHandle(triple[0], triple[1], triple[2]));
            }
            for (long accountId = 1000; accountId < 1064; accountId++) {
                assertThat(handle(hiddenUsers, VIEWER_ID, GAME_ID, accountId)).matches(HANDLE_PATTERN);
            }
        }

        @Test
        void anotherKey_anotherHandle() {
            HiddenUsers underAnotherKey = new HiddenUsers(personDisplayWithKey(OTHER_KEY_32));

            assertThat(handle(underAnotherKey, VIEWER_ID, GAME_ID, X_ID))
                    .matches(HANDLE_PATTERN)
                    .isNotEqualTo(handle(hiddenUsers, VIEWER_ID, GAME_ID, X_ID));
        }

        @Test
        void fieldSeparatorMatters_viewer1Game23_differsFromViewer12Game3() {
            assertThat(handle(hiddenUsers, 1L, 23L, X_ID)).isNotEqualTo(handle(hiddenUsers, 12L, 3L, X_ID));
        }

        @Test
        void concurrentCalls_sameHandles() throws Exception {
            int threads = 8;
            int calls = 500;
            List<Long> accounts = LongStream.range(100, 100 + threads).boxed().toList();
            Map<Long, String> expected = new HashMap<>();
            for (Long account : accounts) {
                expected.put(account, handle(hiddenUsers, VIEWER_ID, GAME_ID, account));
            }
            BlockedUserContext context = contextOf(
                    VIEWER_ID, accounts.stream().map(id -> block(VIEWER_ID, id)).toArray(UserBlock[]::new));
            PlaygroundPrincipal viewer = principal(VIEWER_ID);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<List<String>>> results = new ArrayList<>();

            try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
                for (Long account : accounts) {
                    UserGraphQLDto user = user(account);
                    results.add(pool.submit(() -> {
                        start.await();
                        List<String> handles = new ArrayList<>(calls);
                        for (int i = 0; i < calls; i++) {
                            handles.add(
                                    ((HiddenUserGraphQLDto) hiddenUsers.onGame(user, GAME_ID, viewer, context)).id());
                        }
                        return handles;
                    }));
                }
                start.countDown();
                for (int t = 0; t < threads; t++) {
                    assertThat(results.get(t).get()).hasSize(calls).containsOnly(expected.get(accounts.get(t)));
                }
            }
        }
    }

    @Nested
    class AccountFor {

        @Test
        void matchingHandle_returnsThatCandidate() {
            String handle = handle(hiddenUsers, VIEWER_ID, GAME_ID, X_ID);

            assertThat(personDisplay.accountFor(handle, GAME_ID, List.of(A_ID, X_ID, B_ID), principal(VIEWER_ID)))
                    .contains(X_ID);
        }

        @Test
        void handleFromAnotherGame_empty() {
            String handle = handle(hiddenUsers, VIEWER_ID, OTHER_GAME_ID, X_ID);

            assertThat(personDisplay.accountFor(handle, GAME_ID, List.of(X_ID, A_ID), principal(VIEWER_ID)))
                    .isEmpty();
        }

        @Test
        void handleOfAnotherViewer_empty() {
            String handle = handle(hiddenUsers, OTHER_VIEWER_ID, GAME_ID, X_ID);

            assertThat(personDisplay.accountFor(handle, GAME_ID, List.of(X_ID, A_ID), principal(VIEWER_ID)))
                    .isEmpty();
        }

        @Test
        void malformedEmptyOrDecimalId_empty() {
            String handle = handle(hiddenUsers, VIEWER_ID, GAME_ID, X_ID);
            List<Long> candidates = List.of(X_ID, A_ID);
            PlaygroundPrincipal viewer = principal(VIEWER_ID);

            for (String malformed : List.of("", "not base64!", handle.substring(0, 21), String.valueOf(X_ID))) {
                assertThat(personDisplay.accountFor(malformed, GAME_ID, candidates, viewer))
                        .as("a malformed handle matches no one")
                        .isEmpty();
            }
        }

        @Test
        void personNotAmongCandidates_empty() {
            String handle = handle(hiddenUsers, VIEWER_ID, GAME_ID, X_ID);

            assertThat(personDisplay.accountFor(handle, GAME_ID, List.of(A_ID, B_ID), principal(VIEWER_ID)))
                    .isEmpty();
        }

        @Test
        void viewersOwnId_neverMatched() {
            String ownHandle = handle(hiddenUsers, VIEWER_ID, GAME_ID, VIEWER_ID);

            assertThat(personDisplay.accountFor(ownHandle, GAME_ID, List.of(VIEWER_ID, A_ID), principal(VIEWER_ID)))
                    .isEmpty();
        }
    }

    private String handle(HiddenUsers under, Long viewerId, Long gameId, Long accountId) {
        BlockedUserContext context = contextOf(viewerId, block(viewerId, accountId));
        Object entry = under.onGame(user(accountId), gameId, principal(viewerId), context);
        assertThat(entry).isInstanceOf(HiddenUserGraphQLDto.class);
        return ((HiddenUserGraphQLDto) entry).id();
    }

    private static String expectedHandle(long viewerId, long gameId, long accountId) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(KEY_32.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String message = "hidden-user|" + viewerId + "|" + gameId + "|" + accountId;
        byte[] digest = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(digest, 16));
    }

    private BlockedUserContext contextOf(Long viewerId, UserBlock... blocks) {
        Set<Long> counterparts = Arrays.stream(blocks)
                .map(block -> viewerId.equals(block.getBlocker().getId())
                        ? block.getBlocked().getId()
                        : block.getBlocker().getId())
                .collect(Collectors.toSet());
        when(userBlockRepository.findCounterpartIdsOf(viewerId)).thenReturn(counterparts);
        return new BlockedUserContextImpl(viewerId, userBlockRepository);
    }

    private static UserBlock block(Long blockerId, Long blockedId) {
        PlaygroundUser blocker = new PlaygroundUser();
        blocker.setId(blockerId);
        PlaygroundUser blocked = new PlaygroundUser();
        blocked.setId(blockedId);
        UserBlock block = new UserBlock();
        block.setBlocker(blocker);
        block.setBlocked(blocked);
        return block;
    }

    private static UserGraphQLDto user(Long id) {
        UserGraphQLDto user = new UserGraphQLDto();
        user.setId(id);
        user.setUsername("user-" + id);
        user.setDisplayName("User " + id);
        return user;
    }
}
