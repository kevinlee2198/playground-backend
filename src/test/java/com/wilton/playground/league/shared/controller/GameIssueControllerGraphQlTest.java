package com.wilton.playground.league.shared.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.shared.controller.dto.ReportGameIssueInputGraphQLDto;
import com.wilton.playground.league.shared.domain.GameIssueConcernType;
import com.wilton.playground.league.shared.service.GameIssueReportService;
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(GameIssueController.class)
class GameIssueControllerGraphQlTest extends AbstractGraphQlTest {

    private static final Long GAME_ID = 200L;
    private static final UUID REQUEST_ID = UUID.fromString("7f0c3a52-5d0c-4a55-9d53-0f2f6a7f3b11");

    private static final String REPORT_MUTATION = """
            mutation {
              reportGameIssue(input: {
                requestId: "%s", gameId: "200", concernType: INCORRECT_SCORE, note: "Final was 21-19"
              }) {
                __typename
                ... on ReportGameIssueResponse { gameId }
              }
            }
            """.formatted(REQUEST_ID);

    @MockitoBean
    private GameIssueReportService gameIssueReportService;

    @MockitoBean
    private ConversionService conversionService;

    @BeforeEach
    void stubConverter() {
        when(conversionService.convert(any(ReportGameIssueInputGraphQLDto.class), eq(ReportGameIssueRequest.class)))
                .thenAnswer(a -> {
                    ReportGameIssueInputGraphQLDto in = a.getArgument(0);
                    return new ReportGameIssueRequest(in.requestId(), in.gameId(), in.concernType(), in.note());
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
                                REQUEST_ID, GAME_ID, GameIssueConcernType.INCORRECT_SCORE, "Final was 21-19")),
                        any(PlaygroundPrincipal.class));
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
