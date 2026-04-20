package com.wilton.playground.league.shared.service.impl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.shared.event.GameIssueReportedEvent;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

class GameIssueReportServiceImplTest {

    @Mock
    private LeagueRateLimiter rateLimiter;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private GameIssueReportServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameIssueReportServiceImpl(rateLimiter, eventPublisher);
    }

    @Test
    void happyPath_publishesEvent() {
        ReportGameIssueRequest request = new ReportGameIssueRequest(100L, "SCORE_WRONG", "note");

        service.reportGameIssue(request, 42L);

        verify(rateLimiter).tryConsumeOrThrow(eq("reportGameIssue:100:42"), eq(1));
        verify(eventPublisher).publishEvent(any(GameIssueReportedEvent.class));
    }

    @Test
    void rateLimited_throwsAndDoesNotPublish() {
        doThrow(new RateLimitException("limit", 5_000_000_000L))
                .when(rateLimiter)
                .tryConsumeOrThrow(anyString(), anyInt());

        assertThatThrownBy(() -> service.reportGameIssue(new ReportGameIssueRequest(100L, "SCORE_WRONG", null), 42L))
                .isInstanceOf(RateLimitException.class);
        verify(eventPublisher, never()).publishEvent(any());
    }
}
