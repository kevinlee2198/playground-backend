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

    private Account caller;

    @BeforeEach
    void provisionCaller() {
        caller = account("pagewalkerme");
    }

    @Test
    void walkingEveryPage_returnsEveryMatchOnce_inTheOrderOfOnePage() {
        seedRankedUsers();

        List<String> onePage = page(50, null).usernames();

        assertThat(onePage)
                .containsExactly(
                        "pagewalker",
                        "pagewalkerx",
                        "pagewalker04",
                        "pagewalker03",
                        "pagewalker02",
                        "pagewalker01",
                        "pagewalkerxyz1");
        assertThat(walk(1)).isEqualTo(onePage);
        assertThat(walk(2)).isEqualTo(onePage);
        assertThat(walk(3)).isEqualTo(onePage);
    }

    @Test
    void secondPage_returnsTheUsersThatFollowTheFirstPage() {
        seedRankedUsers();

        Page first = page(3, null);
        Page second = page(3, first.endCursor());

        assertThat(first.usernames()).containsExactly("pagewalker", "pagewalkerx", "pagewalker04");
        assertThat(first.hasNextPage()).isTrue();
        assertThat(second.usernames()).containsExactly("pagewalker03", "pagewalker02", "pagewalker01");
        assertThat(second.hasNextPage()).isTrue();
    }

    @Test
    void usersWithTheSameScore_splitAcrossPageBoundaries_areEachReturnedOnceInIdOrder() {
        List<String> tiedByIdDescending = Stream.of(
                        account("pagewalker01"),
                        account("pagewalker02"),
                        account("pagewalker03"),
                        account("pagewalker04"),
                        account("pagewalker05"))
                .sorted(Comparator.comparing(Account::id).reversed())
                .map(Account::username)
                .toList();

        Page first = page(2, null);
        Page second = page(2, first.endCursor());

        assertThat(first.usernames()).isEqualTo(tiedByIdDescending.subList(0, 2));
        assertThat(second.usernames()).isEqualTo(tiedByIdDescending.subList(2, 4));
        assertThat(walk(2)).isEqualTo(tiedByIdDescending);
    }

    @Test
    void aFollowedUser_keepsTheBoostAcrossPages() {
        seedRankedUsers();
        Account followed = account("pagewalkerxyz9");
        followUser(caller.tester(), followed.id());

        assertThat(walk(2))
                .containsExactly(
                        "pagewalker",
                        "pagewalkerxyz9",
                        "pagewalkerx",
                        "pagewalker04",
                        "pagewalker03",
                        "pagewalker02",
                        "pagewalker01",
                        "pagewalkerxyz1");
    }

    @Test
    void theLastPage_hasNoNextPage_andAPageAfterItIsEmpty() {
        account("pagewalker01");
        account("pagewalker02");
        account("pagewalker03");

        Page first = page(2, null);
        Page last = page(2, first.endCursor());
        Page afterLast = page(2, last.endCursor());

        assertThat(first.hasNextPage()).isTrue();
        assertThat(last.usernames()).containsExactly("pagewalker01");
        assertThat(last.hasNextPage()).isFalse();
        assertThat(afterLast.usernames()).isEmpty();
        assertThat(afterLast.hasNextPage()).isFalse();
    }

    @Test
    void theCallerAndBlockedUsers_stayExcludedOnLaterPages() {
        Account blockedByCaller = account("pagewalker06");
        Account blockingCaller = account("pagewalker07");
        account("pagewalker01");
        account("pagewalker02");
        account("pagewalker03");
        account("pagewalker04");
        block(caller, blockedByCaller);
        block(blockingCaller, caller);

        assertThat(walk(2)).containsExactly("pagewalker04", "pagewalker03", "pagewalker02", "pagewalker01");
    }

    private void seedRankedUsers() {
        account("pagewalkerxyz1");
        account("pagewalker01");
        account("pagewalker02");
        account("pagewalkerx");
        account("pagewalker03");
        account("pagewalker");
        account("pagewalker04");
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
        GraphQlTester.Response response = caller.tester()
                .document(SEARCH)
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
        List<String> usernames = new ArrayList<>();
        Page current = page(pageSize, null);
        usernames.addAll(current.usernames());
        while (current.hasNextPage()) {
            assertThat(usernames).hasSizeLessThan(100);
            current = page(pageSize, current.endCursor());
            usernames.addAll(current.usernames());
        }
        return usernames;
    }
}
