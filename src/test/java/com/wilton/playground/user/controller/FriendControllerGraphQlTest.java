package com.wilton.playground.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.user.controller.dto.FriendshipFilterInput;
import com.wilton.playground.user.controller.dto.FriendshipGraphQLDto;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.exception.FriendshipAlreadyExistsException;
import com.wilton.playground.user.exception.SelfActionException;
import com.wilton.playground.user.service.FriendshipService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(FriendController.class)
class FriendControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private FriendshipService friendshipService;

    @MockitoBean
    private ConversionService conversionService;

    // =========================================================================
    // Query: friendships
    // =========================================================================

    @Test
    void friendships_returnsPaginatedResults() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Friendship friendship1 = new Friendship();
        friendship1.setId(10L);
        friendship1.setFriendshipStatus(FriendshipStatus.ACCEPTED);

        Friendship friendship2 = new Friendship();
        friendship2.setId(11L);
        friendship2.setFriendshipStatus(FriendshipStatus.ACCEPTED);

        FriendshipGraphQLDto dto1 = new FriendshipGraphQLDto();
        dto1.setId(10L);
        dto1.setStatus(FriendshipStatus.ACCEPTED);

        FriendshipGraphQLDto dto2 = new FriendshipGraphQLDto();
        dto2.setId(11L);
        dto2.setStatus(FriendshipStatus.ACCEPTED);

        Window<Friendship> window = Window.from(List.of(friendship1, friendship2), ScrollPosition::offset, false);

        when(friendshipService.getFriendships(any(FriendshipFilterInput.class), any(Scrollable.class), any()))
                .thenReturn(window);
        when(conversionService.convert(eq(friendship1), eq(FriendshipGraphQLDto.class)))
                .thenReturn(dto1);
        when(conversionService.convert(eq(friendship2), eq(FriendshipGraphQLDto.class)))
                .thenReturn(dto2);

        graphQlTester
                .document(
                        """
                        query {
                          friendships(input: { status: ACCEPTED }, first: 10) {
                            edges {
                              node {
                                id
                                status
                              }
                            }
                            pageInfo {
                              hasNextPage
                              hasPreviousPage
                            }
                          }
                        }
                        """)
                .execute()
                .path("friendships.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("friendships.edges[0].node.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED")
                .path("friendships.edges[1].node.id")
                .entity(String.class)
                .isEqualTo("11")
                .path("friendships.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    // =========================================================================
    // Mutation: sendFriendRequest
    // =========================================================================

    @Test
    void sendFriendRequest_returnsResponse() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Friendship friendship = new Friendship();
        friendship.setId(20L);
        friendship.setFriendshipStatus(FriendshipStatus.PENDING);

        FriendshipGraphQLDto dto = new FriendshipGraphQLDto();
        dto.setId(20L);
        dto.setStatus(FriendshipStatus.PENDING);

        when(friendshipService.friend(eq("user2"), any())).thenReturn(friendship);
        when(conversionService.convert(friendship, FriendshipGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document(
                        """
                        mutation {
                          sendFriendRequest(input: { userId: "user2" }) {
                            ... on SendFriendRequestResponse {
                              friendship {
                                id
                                status
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("sendFriendRequest.friendship.id")
                .entity(String.class)
                .isEqualTo("20")
                .path("sendFriendRequest.friendship.status")
                .entity(String.class)
                .isEqualTo("PENDING");
    }

    @Test
    void sendFriendRequest_returnsError_userNotFound() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        when(friendshipService.friend(eq("unknown-user"), any()))
                .thenThrow(new ResourceNotFoundException("user", "id", "unknown-user"));

        graphQlTester
                .document(
                        """
                        mutation {
                          sendFriendRequest(input: { userId: "unknown-user" }) {
                            ... on UserNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .errors()
                .satisfy(errors -> {
                    // ResourceNotFoundException is not caught in sendFriendRequest,
                    // so it propagates as a GraphQL error rather than a union type
                    assertThat(errors).isNotEmpty();
                });
    }

    @Test
    void sendFriendRequest_returnsError_selfAction() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        when(friendshipService.friend(eq("user-1"), any()))
                .thenThrow(new SelfActionException("Cannot send friend request to yourself"));

        graphQlTester
                .document(
                        """
                        mutation {
                          sendFriendRequest(input: { userId: "user-1" }) {
                            ... on SelfActionError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("sendFriendRequest.message")
                .entity(String.class)
                .isEqualTo("Cannot send friend request to yourself");
    }

    @Test
    void sendFriendRequest_returnsError_friendshipAlreadyExists() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        when(friendshipService.friend(eq("user2"), any()))
                .thenThrow(new FriendshipAlreadyExistsException(FriendshipStatus.ACCEPTED));

        graphQlTester
                .document(
                        """
                        mutation {
                          sendFriendRequest(input: { userId: "user2" }) {
                            ... on FriendshipAlreadyExistsError {
                              message
                              currentStatus
                            }
                          }
                        }
                        """)
                .execute()
                .path("sendFriendRequest.currentStatus")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    // =========================================================================
    // Mutation: acceptFriendRequest
    // =========================================================================

    @Test
    void acceptFriendRequest_returnsResponse() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Friendship friendship = new Friendship();
        friendship.setId(30L);
        friendship.setFriendshipStatus(FriendshipStatus.ACCEPTED);

        FriendshipGraphQLDto dto = new FriendshipGraphQLDto();
        dto.setId(30L);
        dto.setStatus(FriendshipStatus.ACCEPTED);

        when(friendshipService.acceptFriendRequest(eq("requester-1"), any())).thenReturn(friendship);
        when(conversionService.convert(friendship, FriendshipGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document(
                        """
                        mutation {
                          acceptFriendRequest(input: { requesterId: "requester-1" }) {
                            ... on AcceptFriendRequestResponse {
                              friendship {
                                id
                                status
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("acceptFriendRequest.friendship.id")
                .entity(String.class)
                .isEqualTo("30")
                .path("acceptFriendRequest.friendship.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    @Test
    void acceptFriendRequest_returnsError_friendRequestNotFound() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        when(friendshipService.acceptFriendRequest(eq("unknown-requester"), any()))
                .thenThrow(new ResourceNotFoundException("friendship", "requesterId", "unknown-requester"));

        graphQlTester
                .document(
                        """
                        mutation {
                          acceptFriendRequest(input: { requesterId: "unknown-requester" }) {
                            ... on FriendRequestNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("acceptFriendRequest.message")
                .entity(String.class)
                .matches(msg -> msg.contains("friendship"));
    }

    // =========================================================================
    // Mutation: declineFriendRequest
    // =========================================================================

    @Test
    void declineFriendRequest_returnsResponse() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Friendship friendship = new Friendship();
        friendship.setId(40L);
        friendship.setFriendshipStatus(FriendshipStatus.DECLINED);

        FriendshipGraphQLDto dto = new FriendshipGraphQLDto();
        dto.setId(40L);
        dto.setStatus(FriendshipStatus.DECLINED);

        when(friendshipService.declineFriendRequest(eq("requester-2"), any())).thenReturn(friendship);
        when(conversionService.convert(friendship, FriendshipGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document(
                        """
                        mutation {
                          declineFriendRequest(input: { requesterId: "requester-2" }) {
                            ... on DeclineFriendRequestResponse {
                              friendship {
                                id
                                status
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("declineFriendRequest.friendship.id")
                .entity(String.class)
                .isEqualTo("40")
                .path("declineFriendRequest.friendship.status")
                .entity(String.class)
                .isEqualTo("DECLINED");
    }

    // =========================================================================
    // Mutation: unfriend
    // =========================================================================

    @Test
    void unfriend_returnsResponse() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Friendship friendship = new Friendship();
        friendship.setId(50L);
        friendship.setFriendshipStatus(FriendshipStatus.ACCEPTED);

        FriendshipGraphQLDto dto = new FriendshipGraphQLDto();
        dto.setId(50L);
        dto.setStatus(FriendshipStatus.ACCEPTED);

        when(friendshipService.unfriend(eq("user2"), any())).thenReturn(Optional.of(friendship));
        when(conversionService.convert(friendship, FriendshipGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document(
                        """
                        mutation {
                          unfriend(input: { userId: "user2" }) {
                            ... on UnfriendResponse {
                              friendship {
                                id
                                status
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("unfriend.friendship.id")
                .entity(String.class)
                .isEqualTo("50")
                .path("unfriend.friendship.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    // =========================================================================
    // Mutation: cancelFriendRequest
    // =========================================================================

    @Test
    void cancelFriendRequest_returnsResponse() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Friendship friendship = new Friendship();
        friendship.setId(60L);
        friendship.setFriendshipStatus(FriendshipStatus.PENDING);

        FriendshipGraphQLDto dto = new FriendshipGraphQLDto();
        dto.setId(60L);
        dto.setStatus(FriendshipStatus.PENDING);

        when(friendshipService.cancelFriendRequest(eq("addressee-1"), any())).thenReturn(friendship);
        when(conversionService.convert(friendship, FriendshipGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document(
                        """
                        mutation {
                          cancelFriendRequest(input: { addresseeId: "addressee-1" }) {
                            ... on CancelFriendRequestResponse {
                              friendship {
                                id
                                status
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("cancelFriendRequest.friendship.id")
                .entity(String.class)
                .isEqualTo("60")
                .path("cancelFriendRequest.friendship.status")
                .entity(String.class)
                .isEqualTo("PENDING");
    }

    @Test
    void cancelFriendRequest_returnsError_friendRequestNotFound() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        when(friendshipService.cancelFriendRequest(eq("unknown-addressee"), any()))
                .thenThrow(new ResourceNotFoundException("friendship", "addresseeId", "unknown-addressee"));

        graphQlTester
                .document(
                        """
                        mutation {
                          cancelFriendRequest(input: { addresseeId: "unknown-addressee" }) {
                            ... on FriendRequestNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("cancelFriendRequest.message")
                .entity(String.class)
                .matches(msg -> msg.contains("friendship"));
    }

    // =========================================================================
    // Mutation: blockUser
    // =========================================================================

    @Test
    void blockUser_returnsResponse() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Friendship friendship = new Friendship();
        friendship.setId(70L);
        friendship.setFriendshipStatus(FriendshipStatus.BLOCKED);

        FriendshipGraphQLDto dto = new FriendshipGraphQLDto();
        dto.setId(70L);
        dto.setStatus(FriendshipStatus.BLOCKED);

        when(friendshipService.blockUser(eq("user2"), any())).thenReturn(friendship);
        when(conversionService.convert(friendship, FriendshipGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document(
                        """
                        mutation {
                          blockUser(input: { userId: "user2" }) {
                            ... on BlockUserResponse {
                              friendship {
                                id
                                status
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("blockUser.friendship.id")
                .entity(String.class)
                .isEqualTo("70")
                .path("blockUser.friendship.status")
                .entity(String.class)
                .isEqualTo("BLOCKED");
    }

    @Test
    void blockUser_returnsError_selfAction() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        when(friendshipService.blockUser(eq("user-1"), any()))
                .thenThrow(new SelfActionException("Cannot block yourself"));

        graphQlTester
                .document(
                        """
                        mutation {
                          blockUser(input: { userId: "user-1" }) {
                            ... on SelfActionError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("blockUser.message")
                .entity(String.class)
                .isEqualTo("Cannot block yourself");
    }

    // =========================================================================
    // Mutation: unblockUser
    // =========================================================================

    @Test
    void unblockUser_returnsResponse() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Friendship friendship = new Friendship();
        friendship.setId(80L);
        friendship.setFriendshipStatus(FriendshipStatus.ACCEPTED);

        FriendshipGraphQLDto dto = new FriendshipGraphQLDto();
        dto.setId(80L);
        dto.setStatus(FriendshipStatus.ACCEPTED);

        when(friendshipService.unblockUser(eq("user2"), any())).thenReturn(Optional.of(friendship));
        when(conversionService.convert(friendship, FriendshipGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document(
                        """
                        mutation {
                          unblockUser(input: { userId: "user2" }) {
                            ... on UnblockUserResponse {
                              friendship {
                                id
                                status
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("unblockUser.friendship.id")
                .entity(String.class)
                .isEqualTo("80")
                .path("unblockUser.friendship.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    @Test
    void unblockUser_returnsError_blockNotFound() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        when(friendshipService.unblockUser(eq("user2"), any()))
                .thenThrow(new ResourceNotFoundException("block", "userId", "user2"));

        graphQlTester
                .document(
                        """
                        mutation {
                          unblockUser(input: { userId: "user2" }) {
                            ... on BlockNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("unblockUser.message")
                .entity(String.class)
                .matches(msg -> msg.contains("block"));
    }
}
