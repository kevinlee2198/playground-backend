package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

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

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        insertUser(OWNER_ID, "owner");
        insertUser(A_ID, "a");
        insertUser(B_ID, "b");
        insertUser(C_ID, "c");
        insertUser(D_ID, "d");

        insertBlock(A_ID, OWNER_ID);
        insertBlock(OWNER_ID, B_ID);
        insertBlock(C_ID, D_ID);
        insertBlock(A_ID, B_ID);
        insertBlock(D_ID, OWNER_ID);
        insertBlock(OWNER_ID, D_ID);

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

    @Nested
    class FindCounterpartIdsOf {

        @Test
        void findCounterpartIdsOf_bothDirections_mutualOnce() {
            assertThat(userBlockRepository.findCounterpartIdsOf(OWNER_ID).equals(Set.of(A_ID, B_ID, D_ID)))
                    .as("the owner's counterparts in both directions, the mutual one once")
                    .isTrue();
        }

        @Test
        void findCounterpartIdsOf_bothArmsIndexOnly() {
            jdbc.execute("SET LOCAL enable_seqscan = off");
            jdbc.execute("SET LOCAL enable_bitmapscan = off");
            jdbc.execute("SET LOCAL plan_cache_mode = force_generic_plan");
            jdbc.execute(
                    "PREPARE counterpart_ids_plan AS " + UserBlockRepository.COUNTERPART_IDS.replace(":userId", "$1"));
            List<String> plan = jdbc.queryForList("EXPLAIN (COSTS OFF) EXECUTE counterpart_ids_plan(1)", String.class);
            jdbc.execute("DEALLOCATE counterpart_ids_plan");

            assertThat(plan)
                    .as(String.join("\n", plan))
                    .anyMatch(line -> line.contains("Index Only Scan using user_block_blocker_blocked_ux"))
                    .anyMatch(line -> line.contains("Index Only Scan using user_block_blocked_blocker_idx"))
                    .noneMatch(line -> line.contains("Index Scan using"));
        }
    }

    @Nested
    class LockPairs {

        @Test
        void lockPairs_outsideATransaction_throws() {
            TransactionTemplate noTransaction = new TransactionTemplate(transactionManager);
            noTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);

            assertThatThrownBy(() -> noTransaction.executeWithoutResult(
                            _ -> userBlockRepository.lockPairs(new String[] {"pair-a"})))
                    .isInstanceOf(IllegalTransactionStateException.class);
        }

        @Test
        void lockPairs_takesOneAdvisoryLockPerDistinctHash() {
            userBlockRepository.lockPairs(new String[] {"pair-a", "pair-b", "pair-a"});

            Long advisoryLocks = jdbc.queryForObject(
                    "select count(*) from pg_locks where locktype = 'advisory' and pid = pg_backend_pid()", Long.class);
            assertThat(advisoryLocks).isEqualTo(2);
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
