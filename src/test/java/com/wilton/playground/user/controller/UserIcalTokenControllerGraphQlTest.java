package com.wilton.playground.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.exception.IcalTokenRateLimitException;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.IcalTokenRateLimiter;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserIcalTokenService;
import com.wilton.playground.user.service.UserPreferencesService;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({UserIcalTokenController.class, UserController.class})
class UserIcalTokenControllerGraphQlTest extends AbstractGraphQlTest {

    private static final String ROTATE_MUTATION = """
            mutation {
              rotateIcalToken {
                ... on RotateIcalTokenResponse { icalToken }
              }
            }
            """;

    @MockitoBean
    private UserIcalTokenService userIcalTokenService;

    @MockitoBean
    private IcalTokenRateLimiter icalTokenRateLimiter;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private UserPreferencesService userPreferencesService;

    @MockitoBean
    private UserPreferencesRepository userPreferencesRepository;

    @MockitoBean
    private FollowRepository followRepository;

    @Nested
    class IcalToken {

        @Test
        void resolvesTokenOnCurrentUser() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            PlaygroundUser user = new PlaygroundUser();
            user.setId(1L);
            user.setUsername("testuser");
            when(playgroundUserService.getUserStrict(1L, principal)).thenReturn(user);
            when(userIcalTokenService.getOrCreateIcalToken(1L)).thenReturn("tok");

            graphQlTester
                    .document("query { me { icalToken } }")
                    .execute()
                    .path("me.icalToken")
                    .entity(String.class)
                    .isEqualTo("tok");
        }
    }

    @Nested
    class RotateIcalToken {

        @Test
        void returnsNewToken() {
            setAuthentication(TestConstants.principal(1L));
            when(userIcalTokenService.rotateIcalToken(1L)).thenReturn("rotated");

            graphQlTester
                    .document(ROTATE_MUTATION)
                    .execute()
                    .path("rotateIcalToken.icalToken")
                    .entity(String.class)
                    .isEqualTo("rotated");
        }

        @Test
        void rotateIcalToken_rateLimited_returnsRateLimitedError() {
            setAuthentication(TestConstants.principal(1L));
            doThrow(new IcalTokenRateLimitException(1_500_000_000L))
                    .when(icalTokenRateLimiter)
                    .tryConsumeOrThrow(1L);

            graphQlTester
                    .document("""
                            mutation {
                              rotateIcalToken {
                                __typename
                                ... on RateLimitedError { message retryAfterSeconds }
                              }
                            }
                            """)
                    .execute()
                    .path("rotateIcalToken.__typename")
                    .entity(String.class)
                    .isEqualTo("RateLimitedError")
                    .path("rotateIcalToken.retryAfterSeconds")
                    .entity(Integer.class)
                    .isEqualTo(2);
            verify(userIcalTokenService, never()).rotateIcalToken(any());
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
