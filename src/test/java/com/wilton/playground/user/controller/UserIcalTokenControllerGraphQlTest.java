package com.wilton.playground.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.service.IcalTokenRateLimiter;
import com.wilton.playground.user.service.UserIcalTokenService;
import java.time.Instant;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(UserIcalTokenController.class)
class UserIcalTokenControllerGraphQlTest extends AbstractGraphQlTest {

    private static final String ROTATE_MUTATION = """
            mutation {
              rotateIcalToken {
                ... on RotateIcalTokenResponse { rotatedAt }
              }
            }
            """;

    @MockitoBean
    private UserIcalTokenService userIcalTokenService;

    @MockitoBean
    private IcalTokenRateLimiter icalTokenRateLimiter;

    @Nested
    class RotateIcalToken {

        @Test
        void returnsRotatedAt() {
            setAuthentication(TestConstants.principal(1L));
            Instant rotatedAt = Instant.parse("2026-03-01T12:00:00Z");
            when(userIcalTokenService.rotateIcalToken(1L)).thenReturn(rotatedAt);

            graphQlTester
                    .document(ROTATE_MUTATION)
                    .execute()
                    .path("rotateIcalToken.rotatedAt")
                    .entity(Instant.class)
                    .isEqualTo(rotatedAt);
        }

        @Test
        void requiresAuthentication() {
            graphQlTester
                    .document(ROTATE_MUTATION)
                    .execute()
                    .errors()
                    .satisfy(errors -> assertThat(errors).isNotEmpty());
            verify(userIcalTokenService, never()).rotateIcalToken(any());
        }
    }
}
