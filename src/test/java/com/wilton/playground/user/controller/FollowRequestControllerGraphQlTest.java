package com.wilton.playground.user.controller;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.user.controller.dto.FollowGraphQLDto;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import java.time.Instant;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({FollowRequestController.class, FollowController.class, UserController.class})
class FollowRequestControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private FollowRequestService followRequestService;

    @MockitoBean
    private FollowService followService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private UserPreferencesService userPreferencesService;

    @MockitoBean
    private FollowRequestRepository followRequestRepository;

    @MockitoBean
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @MockitoBean
    private PlayerService playerService;

    @MockitoBean
    private FollowRepository followRepository;

    @MockitoBean
    private UserPreferencesRepository userPreferencesRepository;

    // =========================================================================
    // Helpers
    // =========================================================================

    private PlaygroundUser buildUser(Long id, String username) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        user.setUsername(username);
        user.setFirstName("First");
        user.setLastName("Last");
        user.setDisplayName("First Last");
        return user;
    }

    private FollowGraphQLDto buildFollowDto(Long id, Long followerId, Long followingId) {
        FollowGraphQLDto dto = new FollowGraphQLDto();
        dto.setId(id);
        dto.setFollowerId(followerId);
        dto.setFollowingId(followingId);
        dto.setCreatedDate(Instant.parse("2026-01-01T00:00:00Z"));
        return dto;
    }

    // =========================================================================
    // Mutation: approveFollowRequest
    // =========================================================================

    @Nested
    class ApproveFollowRequest {

        @Test
        void success_returnsApproveFollowRequestResponse() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            Follow follow = new Follow();
            follow.setId(10L);
            follow.setFollower(buildUser(2L, "requester"));
            follow.setFollowing(buildUser(1L, "target"));

            FollowGraphQLDto followDto = buildFollowDto(10L, 2L, 1L);

            when(followRequestService.approve(eq(1L), eq(principal))).thenReturn(follow);
            when(conversionService.convert(follow, FollowGraphQLDto.class)).thenReturn(followDto);

            graphQlTester
                    .document("""
                            mutation {
                              approveFollowRequest(input: { requestId: "1" }) {
                                __typename
                                ... on ApproveFollowRequestResponse {
                                  follow {
                                    id
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("approveFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("ApproveFollowRequestResponse")
                    .path("approveFollowRequest.follow.id")
                    .entity(String.class)
                    .isEqualTo("10");
        }

        @Test
        void notFound_returnsFollowRequestNotFoundError() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            when(followRequestService.approve(eq(99L), eq(principal)))
                    .thenThrow(new ResourceNotFoundException("FollowRequest", "id", 99L));

            graphQlTester
                    .document("""
                            mutation {
                              approveFollowRequest(input: { requestId: "99" }) {
                                __typename
                                ... on FollowRequestNotFoundError {
                                  message
                                  requestId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("approveFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("FollowRequestNotFoundError")
                    .path("approveFollowRequest.requestId")
                    .entity(String.class)
                    .isEqualTo("99");
        }
    }

    // =========================================================================
    // Mutation: declineFollowRequest
    // =========================================================================

    @Nested
    class DeclineFollowRequest {

        @Test
        void success_returnsDeclineFollowRequestResponse() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            graphQlTester
                    .document("""
                            mutation {
                              declineFollowRequest(input: { requestId: "2" }) {
                                __typename
                                ... on DeclineFollowRequestResponse {
                                  id
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("declineFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("DeclineFollowRequestResponse")
                    .path("declineFollowRequest.id")
                    .entity(String.class)
                    .isEqualTo("2");
        }

        @Test
        void notFound_returnsFollowRequestNotFoundError() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            doThrow(new ResourceNotFoundException("FollowRequest", "id", 99L))
                    .when(followRequestService)
                    .decline(eq(99L), eq(principal));

            graphQlTester
                    .document("""
                            mutation {
                              declineFollowRequest(input: { requestId: "99" }) {
                                __typename
                                ... on FollowRequestNotFoundError {
                                  message
                                  requestId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("declineFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("FollowRequestNotFoundError")
                    .path("declineFollowRequest.requestId")
                    .entity(String.class)
                    .isEqualTo("99");
        }
    }

    // =========================================================================
    // Mutation: cancelFollowRequest
    // =========================================================================

    @Nested
    class CancelFollowRequest {

        @Test
        void success_returnsCancelFollowRequestResponse() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            graphQlTester
                    .document("""
                            mutation {
                              cancelFollowRequest(input: { requestId: "3" }) {
                                __typename
                                ... on CancelFollowRequestResponse {
                                  id
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("cancelFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("CancelFollowRequestResponse")
                    .path("cancelFollowRequest.id")
                    .entity(String.class)
                    .isEqualTo("3");
        }

        @Test
        void notFound_returnsFollowRequestNotFoundError() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            doThrow(new ResourceNotFoundException("FollowRequest", "id", 99L))
                    .when(followRequestService)
                    .cancel(eq(99L), eq(principal));

            graphQlTester
                    .document("""
                            mutation {
                              cancelFollowRequest(input: { requestId: "99" }) {
                                __typename
                                ... on FollowRequestNotFoundError {
                                  message
                                  requestId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("cancelFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("FollowRequestNotFoundError")
                    .path("cancelFollowRequest.requestId")
                    .entity(String.class)
                    .isEqualTo("99");
        }
    }
}
