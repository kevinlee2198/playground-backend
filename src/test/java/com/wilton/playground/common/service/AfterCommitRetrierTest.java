package com.wilton.playground.common.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.common.repository.AfterCommitWorkRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.EventPublication.Status;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.modulith.events.core.EventPublicationRegistry;
import org.springframework.modulith.events.core.PublicationTargetIdentifier;
import org.springframework.modulith.events.core.Staleness;
import org.springframework.modulith.events.core.TargetEventPublication;

class AfterCommitRetrierTest {

    private static final Instant NOW = Instant.parse("2026-05-01T18:00:00Z");

    @Mock
    private EventPublicationRegistry registry;

    @Mock
    private FailedEventPublications failedPublications;

    @Mock
    private AfterCommitWorkRepository workRepository;

    private AfterCommitRetrier retrier;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        retrier =
                new AfterCommitRetrier(registry, failedPublications, workRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void workCutOffTenMinutesAgo_countsAsFailed_beforeTheFailedOnesAreRead() {
        retrier.retry();

        ArgumentCaptor<Staleness> staleness = ArgumentCaptor.captor();
        ArgumentCaptor<ResubmissionOptions> options = ArgumentCaptor.captor();
        InOrder order = inOrder(registry, failedPublications);
        order.verify(registry).markStalePublicationsFailed(staleness.capture());
        order.verify(failedPublications).resubmit(options.capture());
        assertThat(Status.values())
                .allSatisfy(status ->
                        assertThat(staleness.getValue().getStaleness(status)).isEqualTo(Duration.ofMinutes(10)));
        assertThat(options.getValue().getBatchSize()).isEqualTo(Integer.MAX_VALUE);
    }

    @ParameterizedTest
    @CsvSource({"1, 1", "2, 2", "3, 4", "11, 1024"})
    void theWaitDoublesAfterEachAttempt(int attempts, long minutes) {
        Instant dueNow = NOW.minus(Duration.ofMinutes(minutes));

        assertThat(isTried(publication(attempts, dueNow))).isTrue();
        assertThat(isTried(publication(attempts, dueNow.plusMillis(1)))).isFalse();
    }

    @Test
    void neverTriedAgainYet_waitsFromThePublication() {
        TargetEventPublication publication = publication(1, null);
        when(publication.getPublicationDate()).thenReturn(NOW.minus(Duration.ofMinutes(1)));

        assertThat(isTried(publication)).isTrue();
    }

    @Test
    void afterTheLastAttempt_isLeftAlone_andLoggedOnce() {
        TargetEventPublication givenUp = publication(AfterCommitRetrier.MAX_ATTEMPTS, NOW.minus(Duration.ofDays(30)));
        Logger logger = (Logger) LoggerFactory.getLogger(AfterCommitRetrier.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThat(isTried(givenUp)).isFalse();
            assertThat(isTried(givenUp)).isFalse();
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage())
                    .isEqualTo("after_commit_work_given_up publication=%s listener=SomeListener.on(SomeEvent)"
                                    .formatted(givenUp.getIdentifier())
                            + " attempts=12");
        });
    }

    private boolean isTried(TargetEventPublication publication) {
        ArgumentCaptor<ResubmissionOptions> options = ArgumentCaptor.captor();
        retrier.retry();
        verify(failedPublications, atLeastOnce()).resubmit(options.capture());
        return options.getValue().getFilter().test(publication);
    }

    private static TargetEventPublication publication(int attempts, Instant lastAttempt) {
        TargetEventPublication publication = mock(TargetEventPublication.class);
        when(publication.getIdentifier()).thenReturn(UUID.randomUUID());
        when(publication.getTargetIdentifier())
                .thenReturn(PublicationTargetIdentifier.of("SomeListener.on(SomeEvent)"));
        when(publication.getCompletionAttempts()).thenReturn(attempts);
        when(publication.getLastResubmissionDate()).thenReturn(lastAttempt);
        return publication;
    }
}
