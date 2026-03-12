package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.EntityManager;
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

class FriendshipRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private FriendshipRepository friendshipRepository;

    @Autowired
    private EntityManager entityManager;

    private PlaygroundUser alice;
    private PlaygroundUser bob;
    private PlaygroundUser charlie;
    private PlaygroundUser dave;

    @BeforeEach
    void setUp() {
        alice = persistUser("user-alice", "alice");
        bob = persistUser("user-bob", "bob");
        charlie = persistUser("user-charlie", "charlie");
        dave = persistUser("user-dave", "dave");

        persistFriendship(alice, bob, FriendshipStatus.ACCEPTED);
        persistFriendship(alice, charlie, FriendshipStatus.PENDING);
        persistFriendship(dave, alice, FriendshipStatus.ACCEPTED);
        persistFriendship(bob, charlie, FriendshipStatus.BLOCKED);

        entityManager.flush();
        entityManager.clear();
    }

    private PlaygroundUser persistUser(String id, String username) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        user.setUsername(username);
        user.setFirstName(username.substring(0, 1).toUpperCase() + username.substring(1));
        user.setLastName("Test");
        entityManager.persist(user);
        return user;
    }

    private void persistFriendship(PlaygroundUser requester, PlaygroundUser addressee, FriendshipStatus status) {
        Friendship friendship = new Friendship();
        friendship.setRequester(requester);
        friendship.setAddressee(addressee);
        friendship.setFriendshipStatus(status);
        entityManager.persist(friendship);
    }

    @Nested
    class FindByRequesterAndAddressee {

        @Test
        void findsExistingFriendship() {
            Optional<Friendship> result =
                    friendshipRepository.findByRequesterIdAndAddresseeId("user-alice", "user-bob");

            assertThat(result).isPresent();
            assertThat(result.get().getRequester().getId()).isEqualTo("user-alice");
            assertThat(result.get().getAddressee().getId()).isEqualTo("user-bob");
            assertThat(result.get().getFriendshipStatus()).isEqualTo(FriendshipStatus.ACCEPTED);
        }

        @Test
        void reversedDirectionReturnsEmpty() {
            Optional<Friendship> result =
                    friendshipRepository.findByRequesterIdAndAddresseeId("user-bob", "user-alice");

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class BidirectionalLookup {

        @Test
        void findsFriendshipInEitherDirection() {
            Optional<Friendship> forwardResult =
                    friendshipRepository.findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
                            "user-alice", "user-bob", "user-bob", "user-alice");

            assertThat(forwardResult).isPresent();
            assertThat(forwardResult.get().getFriendshipStatus()).isEqualTo(FriendshipStatus.ACCEPTED);
        }

        @Test
        void findsFriendshipWhenProvidedInReverseOrder() {
            Optional<Friendship> reverseResult =
                    friendshipRepository.findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
                            "user-bob", "user-alice", "user-alice", "user-bob");

            assertThat(reverseResult).isPresent();
            assertThat(reverseResult.get().getRequester().getId()).isEqualTo("user-alice");
            assertThat(reverseResult.get().getAddressee().getId()).isEqualTo("user-bob");
        }

        @Test
        void noFriendshipReturnsEmpty() {
            // dave and charlie have no friendship in either direction
            Optional<Friendship> result =
                    friendshipRepository.findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
                            "user-dave", "user-charlie", "user-charlie", "user-dave");

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class FindAcceptedFriendships {

        @Test
        void aliceHasTwoAcceptedFriendships() {
            Window<Friendship> result =
                    friendshipRepository.findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
                            "user-alice",
                            FriendshipStatus.ACCEPTED,
                            "user-alice",
                            FriendshipStatus.ACCEPTED,
                            ScrollPosition.keyset(),
                            Limit.unlimited(),
                            Sort.by("id").ascending());

            assertThat(result.getContent()).hasSize(2);
            assertThat(result.getContent())
                    .extracting(f ->
                            f.getRequester().getId() + "->" + f.getAddressee().getId())
                    .containsExactlyInAnyOrder("user-alice->user-bob", "user-dave->user-alice");
        }

        @Test
        void charlieHasNoAcceptedFriendships() {
            Window<Friendship> result =
                    friendshipRepository.findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
                            "user-charlie",
                            FriendshipStatus.ACCEPTED,
                            "user-charlie",
                            FriendshipStatus.ACCEPTED,
                            ScrollPosition.keyset(),
                            Limit.unlimited(),
                            Sort.by("id").ascending());

            assertThat(result.getContent()).isEmpty();
        }
    }

    @Nested
    class BatchFriendshipLookup {

        @Test
        void aliceLookingUpBobAndCharlieExcludingBlockedFindsTwo() {
            Window<Friendship> result = friendshipRepository
                    .findByRequesterIdAndAddresseeIdInAndFriendshipStatusNotOrAddresseeIdAndRequesterIdInAndFriendshipStatusNot(
                            "user-alice",
                            Set.of("user-bob", "user-charlie"),
                            FriendshipStatus.BLOCKED,
                            "user-alice",
                            Set.of("user-bob", "user-charlie"),
                            FriendshipStatus.BLOCKED,
                            ScrollPosition.keyset(),
                            Limit.unlimited(),
                            Sort.by("id").ascending());

            assertThat(result.getContent()).hasSize(2);
            assertThat(result.getContent())
                    .extracting(Friendship::getFriendshipStatus)
                    .containsExactlyInAnyOrder(FriendshipStatus.ACCEPTED, FriendshipStatus.PENDING);
        }

        @Test
        void daveLookingUpAliceExcludingBlockedFindsOne() {
            Window<Friendship> result = friendshipRepository
                    .findByRequesterIdAndAddresseeIdInAndFriendshipStatusNotOrAddresseeIdAndRequesterIdInAndFriendshipStatusNot(
                            "user-dave",
                            Set.of("user-alice"),
                            FriendshipStatus.BLOCKED,
                            "user-dave",
                            Set.of("user-alice"),
                            FriendshipStatus.BLOCKED,
                            ScrollPosition.keyset(),
                            Limit.unlimited(),
                            Sort.by("id").ascending());

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getContent().get(0).getFriendshipStatus()).isEqualTo(FriendshipStatus.ACCEPTED);
        }
    }
}
