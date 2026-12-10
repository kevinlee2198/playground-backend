package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class UserSearchPagingIntegrationTest extends AbstractIntegrationTest {

    private static final String SEARCH = """
            query($first: Int, $after: String) {
              searchUsers(input: { query: "pagewalker" }, first: $first, after: $after) {
                edges { node { username } }
                pageInfo { hasNextPage endCursor }
              }
            }
            """;

    private record Account(HttpGraphQlTester tester, Long id, String username) {}

    private record Page(List<String> usernames, boolean hasNextPage, String endCursor) {}

    private record RankedUsers(Account top, Account second, List<Account> tied, Account lowest) {

        List<String> inOrder() {
            List<String> usernames = new ArrayList<>();
            usernames.add(top.username());
            usernames.add(second.username());
            usernames.addAll(byIdDescending(tied));
            usernames.add(lowest.username());
            return usernames;
        }
    }

    private Account caller;

    @BeforeEach
    void provisionCaller() {
        caller = account("pagewalkerme");
    }

    @Test
    void walkingEveryPage_returnsEveryMatchOnce_inTheOrderOfOnePage() {
        List<String> ranked = seedRankedUsers().inOrder();

        List<String> onePage = page(50, null).usernames();

        assertThat(onePage).isEqualTo(ranked);
        assertThat(walk(1)).isEqualTo(onePage);
        assertThat(walk(2)).isEqualTo(onePage);
        assertThat(walk(3)).isEqualTo(onePage);
    }

    @Test
    void secondPage_returnsTheUsersThatFollowTheFirstPage() {
        List<String> ranked = seedRankedUsers().inOrder();

        Page first = page(3, null);
        Page second = page(3, first.endCursor());

        assertThat(first.usernames()).isEqualTo(ranked.subList(0, 3));
        assertThat(first.hasNextPage()).isTrue();
        assertThat(second.usernames()).isEqualTo(ranked.subList(3, 6));
        assertThat(second.hasNextPage()).isTrue();
    }

    @Test
    void usersWithTheSameScore_splitAcrossPageBoundaries_areEachReturnedOnceInIdOrder() {
        List<String> tiedByIdDescending = byIdDescending(List.of(
                account("pagewalker01"),
                account("pagewalker02"),
                account("pagewalker03"),
                account("pagewalker04"),
                account("pagewalker05")));

        Page first = page(2, null);
        Page second = page(2, first.endCursor());

        assertThat(first.usernames()).isEqualTo(tiedByIdDescending.subList(0, 2));
        assertThat(second.usernames()).isEqualTo(tiedByIdDescending.subList(2, 4));
        assertThat(walk(2)).isEqualTo(tiedByIdDescending);
    }

    @Test
    void aFollowedUser_keepsTheBoostAcrossPages() {
        List<String> expected = seedRankedUsers().inOrder();
        Account followed = account("pagewalkerxyz9");
        followUser(caller.tester(), followed.id());
        expected.add(1, followed.username());

        assertThat(walk(2)).isEqualTo(expected);
    }

    @Test
    void theLastPage_hasNoNextPage_andAPageAfterItIsEmpty() {
        List<String> tiedByIdDescending =
                byIdDescending(List.of(account("pagewalker01"), account("pagewalker02"), account("pagewalker03")));

        Page first = page(2, null);
        Page last = page(2, first.endCursor());
        Page afterLast = page(2, last.endCursor());

        assertThat(first.usernames()).isEqualTo(tiedByIdDescending.subList(0, 2));
        assertThat(first.hasNextPage()).isTrue();
        assertThat(last.usernames()).isEqualTo(tiedByIdDescending.subList(2, 3));
        assertThat(last.hasNextPage()).isFalse();
        assertThat(afterLast.usernames()).isEmpty();
        assertThat(afterLast.hasNextPage()).isFalse();
    }

    @Test
    void theCallerAndBlockedUsers_stayExcludedOnLaterPages() {
        Account blockedByCaller = account("pagewalker06");
        Account blockingCaller = account("pagewalker07");
        List<String> visibleByIdDescending = byIdDescending(List.of(
                account("pagewalker01"), account("pagewalker02"), account("pagewalker03"), account("pagewalker04")));
        block(caller, blockedByCaller);
        block(blockingCaller, caller);

        assertThat(walk(2)).isEqualTo(visibleByIdDescending);
    }

    @Test
    void anAnonymousCaller_getsEveryMatchOnceInOrderAcrossPages() {
        RankedUsers seeded = seedRankedUsers();
        List<Account> tiedWithCaller =
                Stream.concat(seeded.tied().stream(), Stream.of(caller)).toList();
        List<String> expected =
                new RankedUsers(seeded.top(), seeded.second(), tiedWithCaller, seeded.lowest()).inOrder();

        assertThat(walk(graphQlTester, 2)).isEqualTo(expected);
    }

    private RankedUsers seedRankedUsers() {
        Account lowest = account("pagewalkerxyz1");
        Account tied01 = account("pagewalker01");
        Account tied02 = account("pagewalker02");
        Account second = account("pagewalkerx");
        Account tied03 = account("pagewalker03");
        Account top = account("pagewalker");
        Account tied04 = account("pagewalker04");
        return new RankedUsers(top, second, List.of(tied01, tied02, tied03, tied04), lowest);
    }

    private static List<String> byIdDescending(List<Account> accounts) {
        return accounts.stream()
                .sorted(Comparator.comparing(Account::id).reversed())
                .map(Account::username)
                .toList();
    }

    private Account account(String username) {
        HttpGraphQlTester tester = authenticatedTester("user-search-paging-" + username, username);
        return new Account(tester, getCurrentUserId(tester), username);
    }

    private static void block(Account blocker, Account blocked) {
        blocker.tester()
                .document("mutation { blockUser(input: { userId: %d }) { __typename } }".formatted(blocked.id()))
                .execute()
                .path("blockUser.__typename")
                .entity(String.class)
                .isEqualTo("BlockUserResponse");
    }

    private Page page(int first, String after) {
        return page(caller.tester(), first, after);
    }

    private static Page page(GraphQlTester tester, int first, String after) {
        GraphQlTester.Response response = tester.document(SEARCH)
                .variable("first", first)
                .variable("after", after)
                .execute();
        response.errors().verify();
        List<String> usernames = response.path("searchUsers.edges[*].node.username")
                .entityList(String.class)
                .get();
        boolean hasNextPage = response.path("searchUsers.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .get();
        String endCursor = usernames.isEmpty()
                ? null
                : response.path("searchUsers.pageInfo.endCursor")
                        .entity(String.class)
                        .get();
        return new Page(usernames, hasNextPage, endCursor);
    }

    private List<String> walk(int pageSize) {
        return walk(caller.tester(), pageSize);
    }

    private static List<String> walk(GraphQlTester tester, int pageSize) {
        List<String> usernames = new ArrayList<>();
        Page current = page(tester, pageSize, null);
        usernames.addAll(current.usernames());
        while (current.hasNextPage()) {
            assertThat(usernames).hasSizeLessThan(100);
            current = page(tester, pageSize, current.endCursor());
            usernames.addAll(current.usernames());
        }
        return usernames;
    }
}
