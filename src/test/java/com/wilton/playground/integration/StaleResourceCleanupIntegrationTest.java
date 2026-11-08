package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import com.wilton.playground.resource.service.ResourceService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.S3Error;

/**
 * {@code cleanupStaleResources} against real Postgres: it deletes more than one batch of stale rows, skips a row
 * another transaction holds locked, and keeps a row whose object S3 failed to delete so the next run retries it.
 */
class StaleResourceCleanupIntegrationTest extends AbstractIntegrationTest {

    private static final int BATCH_SIZE = 1_000;
    private static final long USER_ID = 900_001L;

    @Autowired
    private ResourceService resourceService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private S3Client s3Client;

    private final List<List<String>> deletedKeyBatches = new CopyOnWriteArrayList<>();
    private final Set<String> keysS3FailsToDelete = new CopyOnWriteArraySet<>();
    private Instant threshold;

    @BeforeEach
    void setUp() {
        threshold = Instant.now().minus(1, ChronoUnit.HOURS);
        jdbcTemplate.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale)"
                        + " VALUES (?, 'cleanup-sub', 'cleanup', 'C', 'U', 'en')",
                USER_ID);
        doAnswer(invocation -> {
                    DeleteObjectsRequest request = invocation.getArgument(0);
                    List<String> keys = request.delete().objects().stream()
                            .map(identifier -> identifier.key())
                            .toList();
                    deletedKeyBatches.add(keys);
                    List<S3Error> errors = keys.stream()
                            .filter(keysS3FailsToDelete::contains)
                            .map(key -> S3Error.builder()
                                    .key(key)
                                    .code("AccessDenied")
                                    .build())
                            .toList();
                    return DeleteObjectsResponse.builder().errors(errors).build();
                })
                .when(s3Client)
                .deleteObjects(any(DeleteObjectsRequest.class));
    }

    @Test
    void moreThanOneBatch_deletesEveryStaleRow_andEachObjectOnce() {
        seedStaleRequestedRows(2_505);

        int deleted = resourceService.cleanupStaleResources(threshold);

        assertThat(deleted).isEqualTo(2_505);
        assertThat(resourceRows()).isZero();
        assertThat(deletedKeyBatches.stream().map(List::size).toList()).containsExactly(BATCH_SIZE, BATCH_SIZE, 505);
        assertThat(deletedKeyBatches.stream().flatMap(List::stream).distinct().count())
                .isEqualTo(2_505);
    }

    @Test
    void lockedRow_isSkipped_andTheRestAreDeleted() throws Exception {
        seedStaleRequestedRows(BATCH_SIZE + 3);
        Long lockedId = jdbcTemplate.queryForObject(
                "select id from resource_metadata order by id offset 1 limit 1", Long.class);
        String lockedKey =
                jdbcTemplate.queryForObject("select key from resource_metadata where id = ?", String.class, lockedId);

        int deleted;
        try (GameRowLockGate gate = GameRowLockGate.forResourceMetadata(transactionManager, jdbcTemplate, lockedId)) {
            gate.hold();
            // Without SKIP LOCKED this blocks on the held lock and fails on lock_timeout.
            deleted = resourceService.cleanupStaleResources(threshold);
        }

        assertThat(deleted).isEqualTo(BATCH_SIZE + 2);
        assertThat(jdbcTemplate.queryForObject(
                        "select resource_status from resource_metadata where id = ?", String.class, lockedId))
                .isEqualTo("REQUESTED");
        assertThat(resourceRows()).isEqualTo(1);
        assertThat(deletedKeyBatches.stream().flatMap(List::stream)).doesNotContain(lockedKey);
    }

    @Test
    void perKeyDeleteFailure_keepsThatRow_deletesTheRest() {
        seedStaleRequestedRows(3);
        String failedKey = "stale/2";
        keysS3FailsToDelete.add(failedKey);

        int deleted = resourceService.cleanupStaleResources(threshold);

        assertThat(deleted).isEqualTo(2);
        assertThat(jdbcTemplate.queryForList("select key from resource_metadata", String.class))
                .containsExactly(failedKey);
        assertThat(jdbcTemplate.queryForObject("select resource_status from resource_metadata", String.class))
                .isEqualTo("REQUESTED");
    }

    @Test
    void keptRowInTheFirstBatch_doesNotStopPagingToTheNextBatch() {
        seedStaleRequestedRows(BATCH_SIZE + 3);
        // The last row of the first batch: paging must advance from it although it is kept.
        String failedKey = "stale/" + BATCH_SIZE;
        keysS3FailsToDelete.add(failedKey);

        int deleted = resourceService.cleanupStaleResources(threshold);

        assertThat(deleted).isEqualTo(BATCH_SIZE + 2);
        assertThat(jdbcTemplate.queryForList("select key from resource_metadata", String.class))
                .containsExactly(failedKey);
        assertThat(deletedKeyBatches.stream().map(List::size).toList()).containsExactly(BATCH_SIZE, 3);
    }

    @Test
    void skippedLockedRow_isDeletedOnTheNextRun() throws Exception {
        seedStaleRequestedRows(3);
        Long lockedId = jdbcTemplate.queryForObject(
                "select id from resource_metadata order by id offset 1 limit 1", Long.class);

        try (GameRowLockGate gate = GameRowLockGate.forResourceMetadata(transactionManager, jdbcTemplate, lockedId)) {
            gate.hold();
            assertThat(resourceService.cleanupStaleResources(threshold)).isEqualTo(2);
        }
        assertThat(resourceRows()).isEqualTo(1);

        assertThat(resourceService.cleanupStaleResources(threshold)).isEqualTo(1);
        assertThat(resourceRows()).isZero();
    }

    @Test
    void keptRow_isDeletedOnTheNextRun() {
        seedStaleRequestedRows(1);
        keysS3FailsToDelete.add("stale/1");

        assertThat(resourceService.cleanupStaleResources(threshold)).isZero();
        assertThat(resourceRows()).isEqualTo(1);

        keysS3FailsToDelete.clear();

        assertThat(resourceService.cleanupStaleResources(threshold)).isEqualTo(1);
        assertThat(resourceRows()).isZero();
    }

    private void seedStaleRequestedRows(int count) {
        jdbcTemplate.update(
                "INSERT INTO resource_metadata (purpose, owner_entity_id, user_id, filename, key, size, mime_type,"
                        + " resource_status, created_date)"
                        + " SELECT 'GAME_MEDIA', 1, ?, 'f.png', 'stale/' || g, 1, 'image/png', 'REQUESTED',"
                        + " now() - interval '2 days' FROM generate_series(1, ?) g",
                USER_ID,
                count);
    }

    private long resourceRows() {
        Long count = jdbcTemplate.queryForObject("select count(*) from resource_metadata", Long.class);
        return count == null ? 0 : count;
    }
}
