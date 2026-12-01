package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class UserBlockRepositoryTest extends AbstractDataJpaTest {

    private static final Long OWNER_ID = 1L;
    private static final Long A_ID = 2L;
    private static final Long B_ID = 3L;
    private static final Long C_ID = 4L;
    private static final Long D_ID = 5L;

    @Autowired
    private UserBlockRepository userBlockRepository;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void setUp() {
        insertUser(OWNER_ID, "owner");
        insertUser(A_ID, "a");
        insertUser(B_ID, "b");
        insertUser(C_ID, "c");
        insertUser(D_ID, "d");

        // a, b and c are the users and owner the other; d is in neither set
        insertBlock(A_ID, OWNER_ID); // user blocks other: returned
        insertBlock(OWNER_ID, B_ID); // other blocks user: returned
        insertBlock(C_ID, D_ID); // user blocks outsider
        insertBlock(A_ID, B_ID); // user blocks user
        insertBlock(D_ID, OWNER_ID); // outsider blocks other
        insertBlock(OWNER_ID, D_ID); // other blocks outsider

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindPairsBetween {

        @Test
        void findPairsBetween_readsBothDirections() {
            List<UserBlockPairRow> result =
                    userBlockRepository.findPairsBetween(Set.of(A_ID, B_ID, C_ID), Set.of(OWNER_ID));

            assertThat(result)
                    .extracting(UserBlockPairRow::getBlockerId, UserBlockPairRow::getBlockedId)
                    .containsExactlyInAnyOrder(tuple(A_ID, OWNER_ID), tuple(OWNER_ID, B_ID))
                    .doesNotContain(tuple(C_ID, D_ID), tuple(A_ID, B_ID), tuple(D_ID, OWNER_ID), tuple(OWNER_ID, D_ID));
        }
    }

    private void insertUser(Long id, String username) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :keycloakSub, :username, :username, :username, 'en')")
                .setParameter("id", id)
                .setParameter("keycloakSub", "sub-" + id)
                .setParameter("username", username)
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
