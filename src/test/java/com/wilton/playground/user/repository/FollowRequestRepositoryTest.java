package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class FollowRequestRepositoryTest extends AbstractDataJpaTest {

    private static final Long TARGET_ID = 1L;
    private static final Long OTHER_TARGET_ID = 2L;
    private static final Instant FIRST = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant TIE = FIRST.plusSeconds(60);
    private static final Instant LAST = FIRST.plusSeconds(120);

    @Autowired
    private FollowRequestRepository followRequestRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        for (long id = 1; id <= 8; id++) {
            entityManager
                    .createNativeQuery(
                            "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                    + "VALUES (:id, :sub, :sub, 'First', 'Last', 'en')")
                    .setParameter("id", id)
                    .setParameter("sub", "fr-repo-" + id)
                    .executeUpdate();
        }
        insertRequest(30L, 3L, TARGET_ID, FIRST);
        insertRequest(20L, 4L, TARGET_ID, TIE);
        insertRequest(25L, 5L, TARGET_ID, TIE);
        insertRequest(22L, 6L, TARGET_ID, TIE);
        insertRequest(5L, 7L, TARGET_ID, LAST);
        insertRequest(21L, 3L, OTHER_TARGET_ID, TIE);
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class Chunks {

        @Test
        void findChunk_oldestFirst_tiesById_onlyTheTargets() {
            List<Long> ids = followRequestRepository.findChunk(TARGET_ID, 4).stream()
                    .map(PendingFollowRequestRow::getId)
                    .toList();

            assertThat(ids.equals(List.of(30L, 20L, 22L, 25L)))
                    .as("by creation time, ties by id, limited to the size")
                    .isTrue();
        }

        @Test
        void findChunk_readsTheRequester() {
            PendingFollowRequestRow first =
                    followRequestRepository.findChunk(TARGET_ID, 1).getFirst();

            assertThat(first.getRequesterId().equals(3L)).as("the requester").isTrue();
        }

        @Test
        void claimChunk_bindsTheIdsAsOneArray_returnsTheClaimedRequesters() {
            List<Long> claimed = followRequestRepository.claimChunk(TARGET_ID, new Long[] {30L, 20L, 21L, 99L});

            assertThat(claimed).containsExactlyInAnyOrder(3L, 4L);
            assertThat(jdbc.queryForList("select id from follow_request order by id", Long.class))
                    .containsExactly(5L, 21L, 22L, 25L);
        }

        @Test
        void deleteForTarget_countsOnlyTheTargetsRequest() {
            assertThat(followRequestRepository.deleteForTarget(20L, OTHER_TARGET_ID))
                    .isZero();
            assertThat(followRequestRepository.deleteForTarget(20L, TARGET_ID)).isOne();
            assertThat(followRequestRepository.deleteForTarget(20L, TARGET_ID)).isZero();
        }

        @Test
        void deleteForRequester_countsOnlyTheRequestersRequest() {
            assertThat(followRequestRepository.deleteForRequester(20L, 3L)).isZero();
            assertThat(followRequestRepository.deleteForRequester(20L, 4L)).isOne();
        }

        @Test
        void findChunk_planIsIndexScanBackward_noSort() {
            List<String> plan = plan(
                    FollowRequestRepository.CHUNK.replace(":targetId", "$1").replace(":size", "$2::int"), "(1, 100)");

            assertThat(plan)
                    .as(String.join("\n", plan))
                    .anyMatch(line -> line.contains("Index Scan Backward using follow_request_target_created_idx"))
                    .noneMatch(line -> line.contains("Sort"));
        }

        @Test
        void findPublicTargetsWithPendingRequests_onlyPublicAccountsWithARequest() {
            jdbc.update("insert into user_preferences (id, user_id, profile_visibility) values"
                    + " (1, 1, 'PUBLIC'), (2, 2, 'PRIVATE'), (8, 8, 'PUBLIC')");

            assertThat(followRequestRepository.findPublicTargetsWithPendingRequests())
                    .containsExactly(TARGET_ID);
        }

        @Test
        void incomingList_planIsIndexScan_noSort() {
            List<String> plan = plan(
                    "select * from follow_request where target_id = $1 order by created_date desc, id desc limit 21",
                    "(1)");

            assertThat(plan)
                    .as(String.join("\n", plan))
                    .anyMatch(line -> line.contains("Index Scan using follow_request_target_created_idx"))
                    .noneMatch(line -> line.contains("Sort"));
        }
    }

    private List<String> plan(String sql, String arguments) {
        jdbc.execute("SET LOCAL enable_seqscan = off");
        jdbc.execute("SET LOCAL enable_bitmapscan = off");
        jdbc.execute("SET LOCAL plan_cache_mode = force_generic_plan");
        jdbc.execute("PREPARE follow_request_plan AS " + sql);
        List<String> plan =
                jdbc.queryForList("EXPLAIN (COSTS OFF) EXECUTE follow_request_plan" + arguments, String.class);
        jdbc.execute("DEALLOCATE follow_request_plan");
        return plan;
    }

    private void insertRequest(Long id, Long requesterId, Long targetId, Instant createdDate) {
        entityManager
                .createNativeQuery("INSERT INTO follow_request (id, requester_id, target_id, created_date) "
                        + "VALUES (:id, :requesterId, :targetId, :createdDate)")
                .setParameter("id", id)
                .setParameter("requesterId", requesterId)
                .setParameter("targetId", targetId)
                .setParameter("createdDate", Timestamp.from(createdDate))
                .executeUpdate();
    }
}
