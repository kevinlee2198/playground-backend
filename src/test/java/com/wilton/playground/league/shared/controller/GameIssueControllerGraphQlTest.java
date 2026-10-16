package com.wilton.playground.league.shared.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.shared.controller.dto.ReportGameIssueInputGraphQLDto;
import com.wilton.playground.league.shared.domain.GameIssueConcernType;
import com.wilton.playground.league.shared.service.GameIssueReportService;
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(GameIssueController.class)
class GameIssueControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GAME_ID = 200L;

    private static final String REPORT_MUTATION = """
            mutation {
              reportGameIssue(input: { gameId: "200", concernType: INCORRECT_SCORE, note: "Final was 21-19" }) {
                __typename
                ... on ReportGameIssueResponse { gameId }
                ... on GameNotFoundError { message gameId }
                ... on RateLimitError { retryAfterSeconds }
              }
            }
            """;

    @MockitoBean
    private GameIssueReportService gameIssueReportService;

    @MockitoBean
    private ConversionService conversionService;

    @BeforeEach
    void stubConverter() {
        when(conversionService.convert(any(ReportGameIssueInputGraphQLDto.class), eq(ReportGameIssueRequest.class)))
                .thenAnswer(a -> {
                    ReportGameIssueInputGraphQLDto in = a.getArgument(0);
                    return new ReportGameIssueRequest(in.gameId(), in.concernType(), in.note());
                });
    }

    @Test
    void reportGameIssue_happyPath_returnsResponseAndPassesRequest() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());

        graphQlTester
                .document(REPORT_MUTATION)
                .execute()
                .path("reportGameIssue.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameIssueResponse")
                .path("reportGameIssue.gameId")
                .entity(String.class)
                .isEqualTo("200");

        verify(gameIssueReportService)
                .reportGameIssue(
                        eq(new ReportGameIssueRequest(
                                GAME_ID, GameIssueConcernType.INCORRECT_SCORE, "Final was 21-19")),
                        any(PlaygroundPrincipal.class));
    }

    @Test
    void reportGameIssue_missingGame_returnsGameNotFoundError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new ResourceNotFoundException("game", "id", GAME_ID))
                .when(gameIssueReportService)
                .reportGameIssue(any(), any());

        graphQlTester
                .document(REPORT_MUTATION)
                .execute()
                .path("reportGameIssue.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("reportGameIssue.gameId")
                .entity(String.class)
                .isEqualTo("200");
    }

    @Test
    void reportGameIssue_unreadableGame_returnsGameNotFoundErrorWithoutLeakingExistence() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new AccessDeniedException("denied"))
                .when(gameIssueReportService)
                .reportGameIssue(any(), any());

        graphQlTester
                .document(REPORT_MUTATION)
                .execute()
                .path("reportGameIssue.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError");
    }

    @Test
    void reportGameIssue_rateLimited_returnsRateLimitError() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        doThrow(new RateLimitException("Rate limit exceeded", TimeUnit.SECONDS.toNanos(60)))
                .when(gameIssueReportService)
                .reportGameIssue(any(), any());

        graphQlTester
                .document(REPORT_MUTATION)
                .execute()
                .path("reportGameIssue.__typename")
                .entity(String.class)
                .isEqualTo("RateLimitError")
                .path("reportGameIssue.retryAfterSeconds")
                .entity(Integer.class)
                .isEqualTo(60);
    }

    @Test
    void reportGameIssue_noteOver1000Chars_isRejectedBeforeService() {
        PlaygroundPrincipal p = TestConstants.principal1();
        setAuthentication(p);
        stubNoBlockedUsers(p.id());
        String longNote = "x".repeat(1001);

        graphQlTester
                .document("""
                        mutation {
                          reportGameIssue(input: { gameId: "200", concernType: OTHER, note: "%s" }) {
                            __typename
                          }
                        }
                        """.formatted(longNote))
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors).isNotEmpty());

        verify(gameIssueReportService, never()).reportGameIssue(any(), any());
    }

    @Test
    void reportGameIssue_unauthenticated_isRejectedBeforeService() {
        graphQlTester
                .document(REPORT_MUTATION)
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors).isNotEmpty());

        verify(gameIssueReportService, never()).reportGameIssue(any(), any());
    }
}
