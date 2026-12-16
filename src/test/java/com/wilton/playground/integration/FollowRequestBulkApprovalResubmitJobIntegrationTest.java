package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doCallRealMethod;

import com.wilton.playground.user.job.FollowRequestBulkApprovalResubmitJob;
import com.wilton.playground.user.service.FollowRequestService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.core.EventPublicationRegistry;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

class FollowRequestBulkApprovalResubmitJobIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String NEW_FOLLOWER_EVENT = "com.wilton.playground.user.service.dto.event.NewFollowerEvent";

    @MockitoSpyBean
    private FollowRequestService followRequestService;

    @Autowired
    private EventPublicationRegistry eventPublicationRegistry;

    @Autowired
    private FailedEventPublications failedEventPublications;

    private FollowRequestBulkApprovalResubmitJob resubmitJob;

    private Account owner;

    @BeforeEach
    void provisionOwner() {
        resubmitJob = new FollowRequestBulkApprovalResubmitJob(eventPublicationRegistry, failedEventPublications);
        owner = account("fbj-owner");
        setVisibility(owner, "PRIVATE");
    }

    @Test
    void failedBulk_resubmittedByTheJob_allApproved() {
        insertBacklog(owner.id(), 250);
        doCallRealMethod()
                .doThrow(new IllegalStateException("Chunk failed"))
                .doCallRealMethod()
                .when(followRequestService)
                .approveNextChunk(anyLong(), any(), anyInt());

        setVisibility(owner, "PUBLIC");
        awaitBulkPublications("FAILED", 1);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from event_publication where event_type = ? and completion_date is null",
                        Long.class,
                        BULK_EVENT))
                .as("a failed publication stays incomplete")
                .isOne();
        assertThat(followersOf(owner.id())).isEqualTo(100);
        assertThat(pendingFor(owner.id())).isEqualTo(150);

        resubmitJob.execute(null);
        awaitBulkPublications("COMPLETED", 1);

        assertThat(followersOf(owner.id())).isEqualTo(250);
        assertThat(pendingFor(owner.id())).isZero();
        assertThat(bulkAttempts()).as("the first attempt and one resubmission").isEqualTo(List.of(2));

        resubmitJob.execute(null);
        awaitEventPublicationsDrained();

        assertThat(bulkAttempts())
                .as("a completed publication is not resubmitted")
                .isEqualTo(List.of(2));
        assertThat(bulkPublications("COMPLETED")).isOne();
    }

    @Test
    void crashedBulk_staleProcessingPublication_failedAndResubmittedByTheJob() {
        setVisibility(owner, "PUBLIC");
        awaitBulkPublications("COMPLETED", 1);
        insertBacklog(owner.id(), 120);
        jdbcTemplate.update(
                "insert into event_publication select gen_random_uuid(), event_type, listener_id,"
                        + " serialized_event, 'PROCESSING', now() - interval '29 minutes', null, null, 0"
                        + " from event_publication where event_type = ?",
                BULK_EVENT);
        jdbcTemplate.update(
                "update event_publication set status = 'PROCESSING', completion_date = null,"
                        + " publication_date = now() - interval '31 minutes'"
                        + " where event_type = ? and status = 'COMPLETED'",
                BULK_EVENT);

        resubmitJob.execute(null);
        awaitBulkPublications("COMPLETED", 1);

        assertThat(followersOf(owner.id())).isEqualTo(120);
        assertThat(pendingFor(owner.id())).isZero();
        assertThat(jdbcTemplate.queryForList(
                        "select status || ':' || completion_attempts from event_publication where event_type = ?"
                                + " order by publication_date",
                        String.class,
                        BULK_EVENT))
                .as("the publication older than 30 minutes was resubmitted, the younger one left processing")
                .containsExactly("COMPLETED:2", "PROCESSING:0");
        jdbcTemplate.update("update event_publication set status = 'COMPLETED', completion_date = now()"
                + " where status = 'PROCESSING'");
    }

    @Test
    void resubmitJob_resubmitsOnlyBulkApprovalPublications() {
        failedNewFollowerPublications(1);

        resubmitJob.execute(null);
        awaitBulkPublications("COMPLETED", 1);

        assertThat(bulkAttempts()).isEqualTo(List.of(2));
        assertThat(otherListenerStates())
                .as("another listener's failed publication is left failed and untried")
                .containsExactly("FAILED:0");
    }

    @Test
    void resubmitJob_behindMoreThanABatchOfOtherFailures_stillResubmitsBulkApproval() {
        failedNewFollowerPublications(101);

        resubmitJob.execute(null);
        awaitBulkPublications("COMPLETED", 1);

        assertThat(bulkAttempts()).isEqualTo(List.of(2));
        assertThat(otherListenerStates()).hasSize(101).containsOnly("FAILED:0");
    }

    private void failedNewFollowerPublications(int count) {
        Account follower = account("fbj-follower");
        setVisibility(owner, "PUBLIC");
        awaitBulkPublications("COMPLETED", 1);
        assertThat(follow(follower, owner)).isEqualTo("FollowUserResponse");
        awaitEventPublicationsDrained();
        jdbcTemplate.update(
                "insert into event_publication select gen_random_uuid(), event_type, listener_id, serialized_event,"
                        + " 'FAILED', now() - interval '2 hours' + g * interval '1 second', null, null, 0"
                        + " from (select * from event_publication where event_type = ? limit 1) p,"
                        + " generate_series(1, ?) g",
                NEW_FOLLOWER_EVENT,
                count);
        jdbcTemplate.update(
                "update event_publication set status = 'FAILED', completion_date = null,"
                        + " publication_date = now() - interval '1 hour' where event_type = ?",
                BULK_EVENT);
    }

    private List<String> otherListenerStates() {
        return jdbcTemplate.queryForList(
                "select status || ':' || completion_attempts from event_publication"
                        + " where event_type = ? and publication_date < now() - interval '90 minutes'",
                String.class,
                NEW_FOLLOWER_EVENT);
    }

    private List<Integer> bulkAttempts() {
        return jdbcTemplate.queryForList(
                "select completion_attempts from event_publication where event_type = ?", Integer.class, BULK_EVENT);
    }
}
