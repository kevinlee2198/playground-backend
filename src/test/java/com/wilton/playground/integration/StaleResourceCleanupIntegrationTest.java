package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import com.wilton.playground.resource.service.ResourceService;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;

/**
 * {@code cleanupStaleResources} against real Postgres: it deletes more than one batch of stale rows, and a row
 * that a confirm promoted while the job waited on its lock is skipped, with its object left in storage.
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
                    deletedKeyBatches.add(request.delete().objects().stream()
                            .map(identifier -> identifier.key())
                            .toList());
                    return DeleteObjectsResponse.builder().build();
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
    void rowPromotedByConfirmFirst_isSkipped_andTheRestAreStillDeleted() throws Exception {
        seedStaleRequestedRows(BATCH_SIZE + 3);
        Long promotedId = jdbcTemplate.queryForObject(
                "select id from resource_metadata order by id offset 1 limit 1", Long.class);
        String promotedKey =
                jdbcTemplate.queryForObject("select key from resource_metadata where id = ?", String.class, promotedId);
        CountDownLatch rowLocked = new CountDownLatch(1);
        CountDownLatch commitConfirm = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> confirm =
                    pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                        jdbcTemplate.queryForObject(
                                "select id from resource_metadata where id = ? for no key update",
                                Long.class,
                                promotedId);
                        jdbcTemplate.update(
                                "update resource_metadata set resource_status = 'PERMANENT' where id = ?", promotedId);
                        rowLocked.countDown();
                        awaitUninterruptibly(commitConfirm);
                    }));
            assertThat(rowLocked.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Integer> cleanup = pool.submit(() -> resourceService.cleanupStaleResources(threshold));
            awaitCleanupBlockedOnRowLock();
            commitConfirm.countDown();
            confirm.get(5, TimeUnit.SECONDS);

            assertThat(cleanup.get(10, TimeUnit.SECONDS)).isEqualTo(BATCH_SIZE + 2);
        } finally {
            commitConfirm.countDown();
            pool.shutdownNow();
        }

        assertThat(jdbcTemplate.queryForObject(
                        "select resource_status from resource_metadata where id = ?", String.class, promotedId))
                .isEqualTo("PERMANENT");
        assertThat(resourceRows()).isEqualTo(1);
        assertThat(deletedKeyBatches.stream().flatMap(List::stream)).doesNotContain(promotedKey);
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

    private void awaitCleanupBlockedOnRowLock() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(8))
                .pollInterval(Duration.ofMillis(20))
                .until(() -> jdbcTemplate.queryForObject(
                                "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"
                                        + " and query ilike '%resource_metadata%'",
                                Long.class)
                        >= 1);
    }

    private static void awaitUninterruptibly(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
