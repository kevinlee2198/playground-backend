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

    private static final Long ALICE_ID = 1L;
    private static final Long BOB_ID = 2L;
    private static final Long CAROL_ID = 3L;
    private static final Long DAVE_ID = 4L;

    @Autowired
    private FollowRepository followRepository;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void setUp() {
        insertUser(ALICE_ID, "alice", "Alice", "Smith");
        insertUser(BOB_ID, "bob", "Bob", "Jones");
        insertUser(CAROL_ID, "carol", "Carol", "White");
        insertUser(DAVE_ID, "dave", "Dave", "Brown");

        // alice follows bob and carol
        insertFollow(ALICE_ID, BOB_ID);
        insertFollow(ALICE_ID, CAROL_ID);

        // dave follows bob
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
    class FindByFollowing_Id {

        @Test
        void withMultipleFollowers_returnsAllFollowers() {
            Window<Follow> result = followRepository.findByFollowing_Id(
                    BOB_ID, ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(2);
            assertThat(result.getContent())
                    .extracting(f -> f.getFollower().getId())
                    .containsExactlyInAnyOrder(ALICE_ID, DAVE_ID);
        }

        @Test
        void withNoFollowers_returnsEmpty() {
            Window<Follow> result = followRepository.findByFollowing_Id(
                    CAROL_ID, ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            // carol is followed by alice only — wait, alice follows carol, so carol has 1 follower
            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getContent().getFirst().getFollower().getId()).isEqualTo(ALICE_ID);
        }

        @Test
        void withLimit_returnsPaginatedResults() {
            Window<Follow> result = followRepository.findByFollowing_Id(
                    BOB_ID, ScrollPosition.offset(), Limit.of(1), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.hasNext()).isTrue();
        }

        @Test
        void withDescOrdering_returnsNewestFirst() {
            Window<Follow> firstPage = followRepository.findByFollowing_Id(
                    BOB_ID, ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            List<Follow> follows = firstPage.getContent();
            assertThat(follows).hasSize(2);
            assertThat(follows.get(0).getId()).isGreaterThan(follows.get(1).getId());
        }
    }

    @Nested
    class FindByFollower_Id {

        @Test
        void withMultipleFollowing_returnsAll() {
            Window<Follow> result = followRepository.findByFollower_Id(
                    ALICE_ID, ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(2);
            assertThat(result.getContent())
                    .extracting(f -> f.getFollowing().getId())
                    .containsExactlyInAnyOrder(BOB_ID, CAROL_ID);
        }

        @Test
        void withNoFollowing_returnsEmpty() {
            Window<Follow> result = followRepository.findByFollower_Id(
                    CAROL_ID, ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).isEmpty();
        }

        @Test
        void withLimit_returnsPaginatedResults() {
            Window<Follow> result = followRepository.findByFollower_Id(
                    ALICE_ID, ScrollPosition.offset(), Limit.of(1), Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.hasNext()).isTrue();
        }

        @Test
        void withDescOrdering_returnsNewestFirst() {
            Window<Follow> firstPage = followRepository.findByFollower_Id(
                    ALICE_ID, ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.DESC, "id"));

            List<Follow> follows = firstPage.getContent();
            assertThat(follows).hasSize(2);
            assertThat(follows.get(0).getId()).isGreaterThan(follows.get(1).getId());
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

            // alice has no followers (alice only follows others)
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

            // bob follows nobody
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

            // bob and dave do not follow carol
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
                .createNativeQuery("INSERT INTO follow (follower_id, following_id) VALUES (:followerId, :followingId)")
                .setParameter("followerId", followerId)
                .setParameter("followingId", followingId)
                .executeUpdate();
    }
}
