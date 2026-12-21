package com.wilton.playground.user.repository;

import static com.wilton.playground.user.repository.FollowSpecifications.followersOf;
import static com.wilton.playground.user.repository.FollowSpecifications.followingOf;
import static com.wilton.playground.user.repository.FollowSpecifications.mutualFollowsOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.user.controller.converter.FollowToFollowGraphQLDto;
import com.wilton.playground.user.controller.converter.PlaygroundUserToUserGraphQLDto;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(
        properties =
                "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.wilton.playground.user.repository.FollowRepositoryTest$CapturedSql")
class FollowRepositoryTest extends AbstractDataJpaTest {

    private static final Long ALICE_ID = 1L;
    private static final Long BOB_ID = 2L;
    private static final Long CAROL_ID = 3L;
    private static final Long DAVE_ID = 4L;
    private static final Instant FIRST_FOLLOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdDate"), Sort.Order.desc("id"));

    @Autowired
    private FollowRepository followRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private int followsInserted;

    @BeforeEach
    void setUp() {
        insertUser(ALICE_ID, "alice", "Alice", "Smith");
        insertUser(BOB_ID, "bob", "Bob", "Jones");
        insertUser(CAROL_ID, "carol", "Carol", "White");
        insertUser(DAVE_ID, "dave", "Dave", "Brown");

        insertFollow(ALICE_ID, BOB_ID);
        insertFollow(ALICE_ID, CAROL_ID);

        insertFollow(DAVE_ID, BOB_ID);

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindByFollower_IdAndFollowing_Id {

        @Test
        void whenFollowExists_returnsFollow() {
            Optional<Follow> result = followRepository.findByFollower_IdAndFollowing_Id(ALICE_ID, BOB_ID);

            assertThat(result).isPresent();
            assertThat(result.get().getFollower().getId()).isEqualTo(ALICE_ID);
            assertThat(result.get().getFollowing().getId()).isEqualTo(BOB_ID);
        }

        @Test
        void whenFollowDoesNotExist_returnsEmpty() {
            Optional<Follow> result = followRepository.findByFollower_IdAndFollowing_Id(BOB_ID, ALICE_ID);

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class ExistsByFollower_IdAndFollowing_Id {

        @Test
        void whenFollowExists_returnsTrue() {
            boolean result = followRepository.existsByFollower_IdAndFollowing_Id(ALICE_ID, BOB_ID);

            assertThat(result).isTrue();
        }

        @Test
        void whenFollowDoesNotExist_returnsFalse() {
            boolean result = followRepository.existsByFollower_IdAndFollowing_Id(BOB_ID, ALICE_ID);

            assertThat(result).isFalse();
        }
    }

    @Nested
    class FollowLists {

        @Test
        void followersOf_noViewer_newestFirst() {
            assertThat(listed(followersOf(BOB_ID, null), Follow::getFollower).equals(List.of(DAVE_ID, ALICE_ID)))
                    .as("bob's followers, newest first")
                    .isTrue();
        }

        @Test
        void followersOf_viewerBlockedByAFollower_leavesThatFollowerOut() {
            insertBlock(DAVE_ID, CAROL_ID);

            assertThat(listed(followersOf(BOB_ID, CAROL_ID), Follow::getFollower)
                            .equals(List.of(ALICE_ID)))
                    .as("the follower who blocked the viewer is left out")
                    .isTrue();
        }

        @Test
        void followersOf_viewerBlocksAFollower_leavesThatFollowerOut() {
            insertBlock(CAROL_ID, ALICE_ID);

            assertThat(listed(followersOf(BOB_ID, CAROL_ID), Follow::getFollower)
                            .equals(List.of(DAVE_ID)))
                    .as("the follower the viewer blocked is left out")
                    .isTrue();
        }

        @Test
        void followingOf_viewerInABlockWithAFollowedAccount_leavesItOut() {
            insertBlock(DAVE_ID, CAROL_ID);

            assertThat(listed(followingOf(ALICE_ID, null), Follow::getFollowing).equals(List.of(CAROL_ID, BOB_ID)))
                    .as("everyone alice follows, newest first")
                    .isTrue();
            assertThat(listed(followingOf(ALICE_ID, DAVE_ID), Follow::getFollowing)
                            .equals(List.of(BOB_ID)))
                    .as("the followed account in a block with the viewer is left out")
                    .isTrue();
        }

        @Test
        void followingOf_followedAccountBlocksTheViewer_leavesItOut() {
            insertBlock(CAROL_ID, DAVE_ID);

            assertThat(listed(followingOf(ALICE_ID, DAVE_ID), Follow::getFollowing)
                            .equals(List.of(BOB_ID)))
                    .as("the followed account that blocked the viewer is left out")
                    .isTrue();
        }

        @Test
        void mutualFollowsOf_onlyThoseWhoFollowBack() {
            insertFollow(BOB_ID, ALICE_ID);

            assertThat(listed(mutualFollowsOf(ALICE_ID), Follow::getFollowing).equals(List.of(BOB_ID)))
                    .as("alice follows bob and carol; only bob follows back")
                    .isTrue();
        }

        private List<Long> listed(Specification<Follow> spec, Function<Follow, PlaygroundUser> side) {
            entityManager.flush();
            return followRepository
                    .findBy(spec, query -> query.sortBy(NEWEST_FIRST).limit(10).scroll(ScrollPosition.keyset()))
                    .stream()
                    .map(follow -> side.apply(follow).getId())
                    .toList();
        }
    }

    @Nested
    class StatementsPerPage {

        private static final int LISTED = 25;
        private static final Long FIRST_LISTED_ID = 101L;
        private static final FollowToFollowGraphQLDto FOLLOW_TO_DTO = new FollowToFollowGraphQLDto();
        private static final PlaygroundUserToUserGraphQLDto USER_TO_DTO = new PlaygroundUserToUserGraphQLDto();

        @ParameterizedTest(name = "page of {0}")
        @ValueSource(ints = {5, 20})
        void followersPage_oneStatement(int pageSize) {
            for (long id = FIRST_LISTED_ID; id < FIRST_LISTED_ID + LISTED; id++) {
                insertUser(id, "listed" + id, "Listed", "Follower");
                insertFollow(id, BOB_ID);
            }

            List<String> statements = statementsFor(
                    followersOf(BOB_ID, CAROL_ID), pageSize, page -> page.forEach(FOLLOW_TO_DTO::convert));

            assertThat(statements).as(String.join("\n", statements)).hasSize(1);
        }

        @ParameterizedTest(name = "page of {0}")
        @ValueSource(ints = {5, 20})
        void followingPage_oneStatement(int pageSize) {
            for (long id = FIRST_LISTED_ID; id < FIRST_LISTED_ID + LISTED; id++) {
                insertUser(id, "listed" + id, "Listed", "Followed");
                insertFollow(ALICE_ID, id);
            }

            List<String> statements = statementsFor(
                    followingOf(ALICE_ID, CAROL_ID), pageSize, page -> page.forEach(FOLLOW_TO_DTO::convert));

            assertThat(statements).as(String.join("\n", statements)).hasSize(1);
        }

        @ParameterizedTest(name = "page of {0}")
        @ValueSource(ints = {5, 20})
        void mutualFollowsPage_oneStatement_withTheUsersTheCallerConverts(int pageSize) {
            for (long id = FIRST_LISTED_ID; id < FIRST_LISTED_ID + LISTED; id++) {
                insertUser(id, "listed" + id, "Listed", "Mutual");
                insertFollow(ALICE_ID, id);
                insertFollow(id, ALICE_ID);
            }

            List<String> statements = statementsFor(
                    mutualFollowsOf(ALICE_ID),
                    pageSize,
                    page -> page.map(Follow::getFollowing).forEach(USER_TO_DTO::convert));

            assertThat(statements).as(String.join("\n", statements)).hasSize(1);
        }

        private List<String> statementsFor(Specification<Follow> spec, int pageSize, Consumer<Window<Follow>> caller) {
            entityManager.flush();
            entityManager.clear();
            CapturedSql.STATEMENTS.clear();
            caller.accept(followRepository.scroll(
                    spec, new Scrollable(ScrollPosition.keyset(), Limit.of(pageSize), NEWEST_FIRST)));
            return List.copyOf(CapturedSql.STATEMENTS);
        }
    }

    @Nested
    class QueryPlans {

        private static final ScrollPosition INSIDE_THE_LIST =
                ScrollPosition.forward(Map.of("createdDate", FIRST_FOLLOW, "id", 1L));

        @Test
        void followersSpec_planIsAntiJoinOnTheKeysetIndex_noSort() {
            List<String> plan = planOf(followersOf(BOB_ID, CAROL_ID), INSIDE_THE_LIST);

            assertThat(plan)
                    .as(String.join("\n", plan))
                    .anyMatch(line -> line.contains("Index Scan using follow_following_id_created_idx"))
                    .anyMatch(line -> line.contains("Anti Join"))
                    .anyMatch(line -> line.contains("Index Only Scan using user_block_"))
                    .noneMatch(line -> line.contains("Seq Scan"))
                    .noneMatch(line -> line.contains("Sort"));
        }

        @Test
        void followersSpec_backward_indexScanBackward_noSort() {
            List<String> plan = planOf(
                    followersOf(BOB_ID, CAROL_ID),
                    ScrollPosition.backward(Map.of("createdDate", FIRST_FOLLOW, "id", 1L)));

            assertThat(plan)
                    .as(String.join("\n", plan))
                    .anyMatch(line -> line.contains("Index Scan Backward using follow_following_id_created_idx"))
                    .noneMatch(line -> line.contains("Sort"));
        }

        @Test
        void followingSpec_planUsesFollowerIndex_noSort() {
            List<String> plan = planOf(followingOf(ALICE_ID, CAROL_ID), INSIDE_THE_LIST);

            assertThat(plan)
                    .as(String.join("\n", plan))
                    .anyMatch(line -> line.contains("Index Scan using follow_follower_id_created_idx"))
                    .anyMatch(line -> line.contains("Anti Join"))
                    .noneMatch(line -> line.contains("Sort"));
        }

        @Test
        void mutualFollowsSpec_planUsesFollowerIndex_probesTheFollowBack_noSort() {
            List<String> plan = planOf(mutualFollowsOf(ALICE_ID), INSIDE_THE_LIST);

            assertThat(plan)
                    .as(String.join("\n", plan))
                    .anyMatch(line -> line.contains("Index Scan using follow_follower_id_created_idx"))
                    .anyMatch(line -> line.contains("follow_follower_following_ux"))
                    .noneMatch(line -> line.contains("Sort"));
        }

        private List<String> planOf(Specification<Follow> spec, ScrollPosition position) {
            CapturedSql.STATEMENTS.clear();
            followRepository.findBy(
                    spec, query -> query.sortBy(NEWEST_FIRST).limit(20).scroll(position));
            String sql = CapturedSql.STATEMENTS.stream()
                    .filter(statement -> statement.contains(" from follow "))
                    .findFirst()
                    .orElseThrow();
            AtomicInteger parameter = new AtomicInteger();
            String numbered = Pattern.compile("\\?").matcher(sql).replaceAll(_ -> "\\$" + parameter.incrementAndGet());
            jdbc.execute("SET LOCAL enable_seqscan = off");
            jdbc.execute("SET LOCAL enable_bitmapscan = off");
            jdbc.execute("SET LOCAL plan_cache_mode = force_generic_plan");
            jdbc.execute("PREPARE follow_list_plan AS " + numbered);
            List<String> plan = jdbc.queryForList(
                    "EXPLAIN (COSTS OFF) EXECUTE follow_list_plan("
                            + String.join(", ", Collections.nCopies(parameter.get(), "NULL")) + ")",
                    String.class);
            jdbc.execute("DEALLOCATE follow_list_plan");
            return plan;
        }
    }

    @Test
    void createdDate_notNull() {
        assertThatThrownBy(() -> entityManager
                        .createNativeQuery("INSERT INTO follow (follower_id, following_id, created_date) "
                                + "VALUES (:followerId, :followingId, NULL)")
                        .setParameter("followerId", CAROL_ID)
                        .setParameter("followingId", DAVE_ID)
                        .executeUpdate())
                .rootCause()
                .hasMessageContaining("null value in column \"created_date\"");
    }

    public static class CapturedSql implements StatementInspector {
        static final List<String> STATEMENTS = new CopyOnWriteArrayList<>();

        @Override
        public String inspect(String sql) {
            STATEMENTS.add(sql);
            return sql;
        }
    }

    @Nested
    class CountFollowersByFollowingIdIn {

        @Test
        void withMultipleUsers_returnsBatchCounts() {
            List<Object[]> result = followRepository.countFollowersByFollowingIdIn(Set.of(BOB_ID, CAROL_ID, ALICE_ID));

            assertThat(result).hasSize(2);

            Object[] bobRow = result.stream()
                    .filter(r -> BOB_ID.equals(((Number) r[0]).longValue()))
                    .findFirst()
                    .orElseThrow();
            assertThat(((Number) bobRow[1]).longValue()).isEqualTo(2L);

            Object[] carolRow = result.stream()
                    .filter(r -> CAROL_ID.equals(((Number) r[0]).longValue()))
                    .findFirst()
                    .orElseThrow();
            assertThat(((Number) carolRow[1]).longValue()).isEqualTo(1L);
        }

        @Test
        void withUserHavingNoFollowers_excludesFromResults() {
            List<Object[]> result = followRepository.countFollowersByFollowingIdIn(Set.of(ALICE_ID));

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class CountFollowingByFollowerIdIn {

        @Test
        void withMultipleUsers_returnsBatchCounts() {
            List<Object[]> result = followRepository.countFollowingByFollowerIdIn(Set.of(ALICE_ID, DAVE_ID, BOB_ID));

            assertThat(result).hasSize(2);

            Object[] aliceRow = result.stream()
                    .filter(r -> ALICE_ID.equals(((Number) r[0]).longValue()))
                    .findFirst()
                    .orElseThrow();
            assertThat(((Number) aliceRow[1]).longValue()).isEqualTo(2L);

            Object[] daveRow = result.stream()
                    .filter(r -> DAVE_ID.equals(((Number) r[0]).longValue()))
                    .findFirst()
                    .orElseThrow();
            assertThat(((Number) daveRow[1]).longValue()).isEqualTo(1L);
        }

        @Test
        void withUserFollowingNobody_excludesFromResults() {
            List<Object[]> result = followRepository.countFollowingByFollowerIdIn(Set.of(BOB_ID));

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class FindByFollower_IdAndFollowing_IdIn {

        @Test
        void withSomeFollowed_returnsOnlyMatchingFollows() {
            List<Follow> result =
                    followRepository.findByFollower_IdAndFollowing_IdIn(ALICE_ID, Set.of(BOB_ID, CAROL_ID, DAVE_ID));

            assertThat(result).hasSize(2);
            assertThat(result).extracting(f -> f.getFollowing().getId()).containsExactlyInAnyOrder(BOB_ID, CAROL_ID);
        }

        @Test
        void withNoneFollowed_returnsEmpty() {
            List<Follow> result =
                    followRepository.findByFollower_IdAndFollowing_IdIn(BOB_ID, Set.of(ALICE_ID, CAROL_ID, DAVE_ID));

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class FindByFollowing_IdAndFollower_IdIn {

        @Test
        void withSomeFollowers_returnsOnlyMatchingFollows() {
            List<Follow> result =
                    followRepository.findByFollowing_IdAndFollower_IdIn(BOB_ID, Set.of(ALICE_ID, CAROL_ID, DAVE_ID));

            assertThat(result).hasSize(2);
            assertThat(result).extracting(f -> f.getFollower().getId()).containsExactlyInAnyOrder(ALICE_ID, DAVE_ID);
        }

        @Test
        void withNoMatchingFollowers_returnsEmpty() {
            List<Follow> result =
                    followRepository.findByFollowing_IdAndFollower_IdIn(CAROL_ID, Set.of(BOB_ID, DAVE_ID));

            assertThat(result).isEmpty();
        }
    }

    private void insertUser(Long id, String username, String firstName, String lastName) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :keycloakSub, :username, :firstName, :lastName, 'en')")
                .setParameter("id", id)
                .setParameter("keycloakSub", "sub-" + id)
                .setParameter("username", username)
                .setParameter("firstName", firstName)
                .setParameter("lastName", lastName)
                .executeUpdate();
    }

    private void insertFollow(Long followerId, Long followingId) {
        entityManager
                .createNativeQuery("INSERT INTO follow (follower_id, following_id, created_date) "
                        + "VALUES (:followerId, :followingId, :createdDate)")
                .setParameter("followerId", followerId)
                .setParameter("followingId", followingId)
                .setParameter("createdDate", Timestamp.from(FIRST_FOLLOW.plusSeconds(followsInserted++)))
                .executeUpdate();
    }

    private void insertBlock(Long blockerId, Long blockedId) {
        entityManager
                .createNativeQuery("INSERT INTO user_block (blocker_id, blocked_id) VALUES (:blockerId, :blockedId)")
                .setParameter("blockerId", blockerId)
                .setParameter("blockedId", blockedId)
                .executeUpdate();
    }
}
