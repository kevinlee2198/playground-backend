package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.user.job.PublicAccountFollowRequestApprovalJob;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.PendingFollowRequestApprover;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

class PublicAccountFollowRequestApprovalJobIntegrationTest extends AbstractFollowIntegrationTest {

    @MockitoSpyBean
    private FollowRequestService followRequestService;

    @Autowired
    private PendingFollowRequestApprover pendingFollowRequestApprover;

    private PublicAccountFollowRequestApprovalJob job;

    private Account owner;

    @BeforeEach
    void provisionOwner() {
        job = new PublicAccountFollowRequestApprovalJob(pendingFollowRequestApprover);
        owner = account("faj-owner");
        setVisibility(owner, "PRIVATE");
    }

    @Test
    void failedRun_pickedUpByTheJob_allApproved_oneNotificationEach() {
        List<Long> requesters = insertBacklog(owner.id(), 250);
        doCallRealMethod()
                .doThrow(new IllegalStateException("Chunk failed"))
                .doCallRealMethod()
                .when(followRequestService)
                .approveNextChunk(anyLong(), anyInt());

        setVisibility(owner, "PUBLIC");
        awaitBulkPublications("FAILED", 1);
        assertThat(followersOf(owner.id())).isEqualTo(100);
        assertThat(pendingFor(owner.id())).isEqualTo(150);

        job.execute(null);
        awaitEventPublicationsDrained();

        assertThat(followersOf(owner.id())).isEqualTo(250);
        assertThat(pendingFor(owner.id())).isZero();
        assertThat(approvalNotificationsPerRequester(requesters))
                .as("every requester is told once, the 100 of the failed run included")
                .hasSize(250)
                .containsOnly(1L);
    }

    @Test
    void pendingRequestOnAPublicAccountWithoutAnyEvent_approvedByTheJob() {
        insertBacklog(owner.id(), 3);
        setVisibilityDirectly(owner, "PUBLIC");

        job.execute(null);

        assertThat(followersOf(owner.id())).isEqualTo(3);
        assertThat(pendingFor(owner.id())).isZero();
        assertThat(bulkPublications("COMPLETED") + bulkPublications("FAILED")).isZero();
    }

    @Test
    void privateAccount_untouched() {
        insertBacklog(owner.id(), 2);

        job.execute(null);

        assertThat(pendingFor(owner.id())).isEqualTo(2);
        assertThat(followersOf(owner.id())).isZero();
        verify(followRequestService, never()).approveNextChunk(eq(owner.id()), anyInt());
    }

    @Test
    void oneAccountFails_theNextIsStillApproved() {
        Account next = account("faj-next");
        insertBacklog(owner.id(), 2);
        insertBacklog(next.id(), 2);
        setVisibilityDirectly(owner, "PUBLIC");
        IllegalStateException failure = new IllegalStateException("Chunk failed for account " + owner.id());
        doThrow(failure).when(followRequestService).approveNextChunk(eq(owner.id()), anyInt());

        List<ILoggingEvent> events = approverLogsDuring(() -> job.execute(null));

        assertThat(pendingFor(owner.id())).isEqualTo(2);
        assertThat(pendingFor(next.id())).isZero();
        assertThat(followersOf(next.id())).isEqualTo(2);
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getFormattedMessage())
                    .isEqualTo("Approving the pending follow requests of a public account failed:"
                            + " java.lang.IllegalStateException at " + failure.getStackTrace()[0])
                    .doesNotContain(failure.getMessage());
        });
    }

    @Test
    void failureWithoutAStackTrace_loggedAtAnUnknownFrame() {
        insertBacklog(owner.id(), 1);
        setVisibilityDirectly(owner, "PUBLIC");
        IllegalStateException failure = new IllegalStateException("Chunk failed");
        failure.setStackTrace(new StackTraceElement[0]);
        doAnswer(invocation -> {
                    throw failure;
                })
                .when(followRequestService)
                .approveNextChunk(eq(owner.id()), anyInt());

        List<ILoggingEvent> events = approverLogsDuring(() -> job.execute(null));

        assertThat(events)
                .extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly("Approving the pending follow requests of a public account failed:"
                        + " java.lang.IllegalStateException at an unknown frame");
    }

    private static List<ILoggingEvent> approverLogsDuring(Runnable action) {
        Logger logger = (Logger) LoggerFactory.getLogger(PendingFollowRequestApprover.class);
        Level level = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.TRACE);
        try {
            assertThatCode(action::run).doesNotThrowAnyException();
        } finally {
            logger.setLevel(level);
            logger.detachAppender(appender);
        }
        return appender.list;
    }

    private List<Long> approvalNotificationsPerRequester(List<Long> requesters) {
        return jdbcTemplate.queryForList(
                "select count(*) from notification where template = 'FOLLOW_REQUEST_APPROVED'"
                        + " and user_id = any(?) group by user_id",
                Long.class,
                (Object) requesters.toArray(Long[]::new));
    }
}
