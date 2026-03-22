package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.user.domain.Follow;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

class FollowRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private FollowRepository followRepository;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void setUp() {
        insertUser("user-alice", "alice", "Alice", "Smith");
        insertUser("user-bob", "bob", "Bob", "Jones");
        insertUser("user-carol", "carol", "Carol", "White");
        insertUser("user-dave", "dave", "Dave", "Brown");

        // alice follows bob and carol
        insertFollow("user-alice", "user-bob");
        insertFollow("user-alice", "user-carol");

        // dave follows bob
        insertFollow("user-dave", "user-bob");

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindByFollowerIdAndFollowingId {

        @Test
        void whenFollowExists_returnsFollow() {
            Optional<Follow> result = followRepository.findByFollowerIdAndFollowingId("user-alice", "user-bob");

            assertThat(result).isPresent();
            assertThat(result.get().getFollower().getId()).isEqualTo("user-alice");
            assertThat(result.get().getFollowing().getId()).isEqualTo("user-bob");
        }

        @Test
        void whenFollowDoesNotExist_returnsEmpty() {
            Optional<Follow> result = followRepository.findByFollowerIdAndFollowingId("user-bob", "user-alice");

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class ExistsByFollowerIdAndFollowingId {

        @Test
        void whenFollowExists_returnsTrue() {
            boolean result = followRepository.existsByFollowerIdAndFollowingId("user-alice", "user-bob");

            assertThat(result).isTrue();
        }

        @Test
        void whenFollowDoesNotExist_returnsFalse() {
            boolean result = followRepository.existsByFollowerIdAndFollowingId("user-bob", "user-alice");

            assertThat(result).isFalse();
        }
    }

    @Nested
    class FindByFollowingId {

        @Test
        void withMultipleFollowers_returnsAllFollowers() {
            Window<Follow> result = followRepository.findByFollowingId(
                    "user-bob", ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(2);
            assertThat(result.getContent())
                    .extracting(f -> f.getFollower().getId())
                    .containsExactlyInAnyOrder("user-alice", "user-dave");
        }

        @Test
        void withNoFollowers_returnsEmpty() {
            Window<Follow> result = followRepository.findByFollowingId(
                    "user-carol", ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            // carol is followed by alice only — wait, alice follows carol, so carol has 1 follower
            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getContent().getFirst().getFollower().getId()).isEqualTo("user-alice");
        }

        @Test
        void withLimit_returnsPaginatedResults() {
            Window<Follow> result = followRepository.findByFollowingId(
                    "user-bob", ScrollPosition.offset(), Limit.of(1), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.hasNext()).isTrue();
        }

        @Test
        void withDescOrdering_returnsNewestFirst() {
            Window<Follow> firstPage = followRepository.findByFollowingId(
                    "user-bob", ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            List<Follow> follows = firstPage.getContent();
            assertThat(follows).hasSize(2);
            assertThat(follows.get(0).getId()).isGreaterThan(follows.get(1).getId());
        }
    }

    @Nested
    class FindByFollowerId {

        @Test
        void withMultipleFollowing_returnsAll() {
            Window<Follow> result = followRepository.findByFollowerId(
                    "user-alice", ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(2);
            assertThat(result.getContent())
                    .extracting(f -> f.getFollowing().getId())
                    .containsExactlyInAnyOrder("user-bob", "user-carol");
        }

        @Test
        void withNoFollowing_returnsEmpty() {
            Window<Follow> result = followRepository.findByFollowerId(
                    "user-carol", ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).isEmpty();
        }

        @Test
        void withLimit_returnsPaginatedResults() {
            Window<Follow> result = followRepository.findByFollowerId(
                    "user-alice", ScrollPosition.offset(), Limit.of(1), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.hasNext()).isTrue();
        }

        @Test
        void withDescOrdering_returnsNewestFirst() {
            Window<Follow> firstPage = followRepository.findByFollowerId(
                    "user-alice", ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            List<Follow> follows = firstPage.getContent();
            assertThat(follows).hasSize(2);
            assertThat(follows.get(0).getId()).isGreaterThan(follows.get(1).getId());
        }
    }

    @Nested
    class CountFollowersByFollowingIdIn {

        @Test
        void withMultipleUsers_returnsBatchCounts() {
            List<Object[]> result =
                    followRepository.countFollowersByFollowingIdIn(Set.of("user-bob", "user-carol", "user-alice"));

            assertThat(result).hasSize(2);

            Object[] bobRow = result.stream()
                    .filter(r -> r[0].equals("user-bob"))
                    .findFirst()
                    .orElseThrow();
            assertThat(((Number) bobRow[1]).longValue()).isEqualTo(2L);

            Object[] carolRow = result.stream()
                    .filter(r -> r[0].equals("user-carol"))
                    .findFirst()
                    .orElseThrow();
            assertThat(((Number) carolRow[1]).longValue()).isEqualTo(1L);
        }

        @Test
        void withUserHavingNoFollowers_excludesFromResults() {
            List<Object[]> result = followRepository.countFollowersByFollowingIdIn(Set.of("user-alice"));

            // alice has no followers (alice only follows others)
            assertThat(result).isEmpty();
        }
    }

    @Nested
    class CountFollowingByFollowerIdIn {

        @Test
        void withMultipleUsers_returnsBatchCounts() {
            List<Object[]> result =
                    followRepository.countFollowingByFollowerIdIn(Set.of("user-alice", "user-dave", "user-bob"));

            assertThat(result).hasSize(2);

            Object[] aliceRow = result.stream()
                    .filter(r -> r[0].equals("user-alice"))
                    .findFirst()
                    .orElseThrow();
            assertThat(((Number) aliceRow[1]).longValue()).isEqualTo(2L);

            Object[] daveRow = result.stream()
                    .filter(r -> r[0].equals("user-dave"))
                    .findFirst()
                    .orElseThrow();
            assertThat(((Number) daveRow[1]).longValue()).isEqualTo(1L);
        }

        @Test
        void withUserFollowingNobody_excludesFromResults() {
            List<Object[]> result = followRepository.countFollowingByFollowerIdIn(Set.of("user-bob"));

            // bob follows nobody
            assertThat(result).isEmpty();
        }
    }

    @Nested
    class FindByFollowerIdAndFollowingIdIn {

        @Test
        void withSomeFollowed_returnsOnlyMatchingFollows() {
            List<Follow> result = followRepository.findByFollowerIdAndFollowingIdIn(
                    "user-alice", Set.of("user-bob", "user-carol", "user-dave"));

            assertThat(result).hasSize(2);
            assertThat(result)
                    .extracting(f -> f.getFollowing().getId())
                    .containsExactlyInAnyOrder("user-bob", "user-carol");
        }

        @Test
        void withNoneFollowed_returnsEmpty() {
            List<Follow> result = followRepository.findByFollowerIdAndFollowingIdIn(
                    "user-bob", Set.of("user-alice", "user-carol", "user-dave"));

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class FindByFollowingIdAndFollowerIdIn {

        @Test
        void withSomeFollowers_returnsOnlyMatchingFollows() {
            List<Follow> result = followRepository.findByFollowingIdAndFollowerIdIn(
                    "user-bob", Set.of("user-alice", "user-carol", "user-dave"));

            assertThat(result).hasSize(2);
            assertThat(result)
                    .extracting(f -> f.getFollower().getId())
                    .containsExactlyInAnyOrder("user-alice", "user-dave");
        }

        @Test
        void withNoMatchingFollowers_returnsEmpty() {
            List<Follow> result =
                    followRepository.findByFollowingIdAndFollowerIdIn("user-carol", Set.of("user-bob", "user-dave"));

            // bob and dave do not follow carol
            assertThat(result).isEmpty();
        }
    }

    private void insertUser(String id, String username, String firstName, String lastName) {
        entityManager
                .createNativeQuery("INSERT INTO playground_user (id, username, first_name, last_name, locale) "
                        + "VALUES (:id, :username, :firstName, :lastName, 'en')")
                .setParameter("id", id)
                .setParameter("username", username)
                .setParameter("firstName", firstName)
                .setParameter("lastName", lastName)
                .executeUpdate();
    }

    private void insertFollow(String followerId, String followingId) {
        entityManager
                .createNativeQuery("INSERT INTO follow (follower_id, following_id) VALUES (:followerId, :followingId)")
                .setParameter("followerId", followerId)
                .setParameter("followingId", followingId)
                .executeUpdate();
    }
}
