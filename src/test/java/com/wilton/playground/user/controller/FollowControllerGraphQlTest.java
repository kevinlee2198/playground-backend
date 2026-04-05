package com.wilton.playground.user.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.user.controller.dto.FollowGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowRequestGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.exception.SelfActionException;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.FollowService.FollowUserResult;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UnfollowResult;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({FollowController.class, FollowRequestController.class, UserController.class})
class FollowControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private FollowService followService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private PlayerService playerService;

    @MockitoBean
    private UserPreferencesService userPreferencesService;

    @MockitoBean
    private FollowRepository followRepository;

    @MockitoBean
    private UserPreferencesRepository userPreferencesRepository;

    @MockitoBean
    private FollowRequestService followRequestService;

    @MockitoBean
    private FollowRequestRepository followRequestRepository;

    // =========================================================================
    // Helpers
    // =========================================================================

    private PlaygroundUser buildUser(String id, String username) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        user.setUsername(username);
        user.setFirstName("First");
        user.setLastName("Last");
        user.setDisplayName("First Last");
        return user;
    }

    private UserGraphQLDto buildUserDto(String id, String username) {
        UserGraphQLDto dto = new UserGraphQLDto();
        dto.setId(id);
        dto.setUsername(username);
        dto.setFirstName("First");
        dto.setLastName("Last");
        dto.setDisplayName("First Last");
        return dto;
    }

    private Follow buildFollow(Long id, PlaygroundUser follower, PlaygroundUser following) {
        Follow follow = new Follow();
        follow.setId(id);
        follow.setFollower(follower);
        follow.setFollowing(following);
        return follow;
    }

    private FollowGraphQLDto buildFollowDto(Long id, String followerId, String followingId) {
        FollowGraphQLDto dto = new FollowGraphQLDto();
        dto.setId(id);
        dto.setFollowerId(followerId);
        dto.setFollowingId(followingId);
        dto.setCreatedDate(Instant.parse("2026-01-01T00:00:00Z"));
        return dto;
    }

    private void stubPublicVisibility(String userId) {
        UserPreferences prefs = new UserPreferences();
        prefs.setProfileVisibility(ProfileVisibility.PUBLIC);
        when(userPreferencesService.getByUserId(userId)).thenReturn(prefs);
        when(userPreferencesService.isProfileVisibleTo(eq(prefs), any(), eq(userId)))
                .thenReturn(true);
    }

    // =========================================================================
    // Mutation: followUser
    // =========================================================================

    @Nested
    class FollowUser {

        @Test
        void success_returnsFollowUserResponse() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser targetUser = buildUser("user-2", "targetuser");
            UserGraphQLDto targetUserDto = buildUserDto("user-2", "targetuser");
            Follow follow = buildFollow(10L, buildUser("user-1", "viewer"), targetUser);

            when(followService.followUser(eq("user-2"), eq(principal)))
                    .thenReturn(new FollowUserResult.InstantFollow(follow));
            when(conversionService.convert(targetUser, UserGraphQLDto.class)).thenReturn(targetUserDto);

            graphQlTester
                    .document("""
                            mutation {
                              followUser(input: { userId: "user-2" }) {
                                __typename
                                ... on FollowUserResponse {
                                  user {
                                    id
                                    username
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("FollowUserResponse")
                    .path("followUser.user.id")
                    .entity(String.class)
                    .isEqualTo("user-2")
                    .path("followUser.user.username")
                    .entity(String.class)
                    .isEqualTo("targetuser");
        }

        @Test
        void selfFollow_returnsSelfActionError() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            when(followService.followUser(eq("user-1"), eq(principal)))
                    .thenThrow(new SelfActionException("Cannot follow yourself"));

            graphQlTester
                    .document("""
                            mutation {
                              followUser(input: { userId: "user-1" }) {
                                __typename
                                ... on SelfActionError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("SelfActionError")
                    .path("followUser.message")
                    .entity(String.class)
                    .isEqualTo("Cannot follow yourself");
        }

        @Test
        void userNotFound_returnsUserNotFoundError() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            when(followService.followUser(eq("unknown-user"), eq(principal)))
                    .thenThrow(new ResourceNotFoundException("user", "id", "unknown-user"));

            graphQlTester
                    .document("""
                            mutation {
                              followUser(input: { userId: "unknown-user" }) {
                                __typename
                                ... on UserNotFoundError {
                                  message
                                  userId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("UserNotFoundError")
                    .path("followUser.userId")
                    .entity(String.class)
                    .isEqualTo("unknown-user");
        }

        @Test
        void blockedUser_returnsUserBlockedError() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubBlockedUser(principal.id(), "user-2");

            when(followService.followUser(eq("user-2"), eq(principal)))
                    .thenThrow(new AccessDeniedException("User is blocked"));

            graphQlTester
                    .document("""
                            mutation {
                              followUser(input: { userId: "user-2" }) {
                                __typename
                                ... on UserBlockedError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("UserBlockedError");
        }

        @Test
        void privateTarget_returnsFollowRequestSentResponse() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser requester = buildUser("user-1", "viewer");
            PlaygroundUser target = buildUser("user-2", "targetuser");
            FollowRequest followRequest = new FollowRequest();
            followRequest.setId(1L);
            followRequest.setRequester(requester);
            followRequest.setTarget(target);
            FollowRequestGraphQLDto requestDto = new FollowRequestGraphQLDto();
            requestDto.setId(1L);
            requestDto.setRequesterId("user-1");
            requestDto.setTargetId("user-2");

            when(followService.followUser(eq("user-2"), eq(principal)))
                    .thenReturn(new FollowUserResult.RequestSent(followRequest));
            when(conversionService.convert(followRequest, FollowRequestGraphQLDto.class))
                    .thenReturn(requestDto);

            graphQlTester
                    .document("""
                            mutation {
                              followUser(input: { userId: "user-2" }) {
                                __typename
                                ... on FollowRequestSentResponse {
                                  followRequest {
                                    id
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("FollowRequestSentResponse")
                    .path("followUser.followRequest.id")
                    .entity(String.class)
                    .isEqualTo("1");
        }

        @Test
        void alreadyRequested_returnsFollowRequestAlreadyExistsError() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            FollowRequest existingRequest = new FollowRequest();
            existingRequest.setId(5L);
            existingRequest.setRequester(buildUser("user-1", "viewer"));
            existingRequest.setTarget(buildUser("user-2", "target"));

            when(followService.followUser(eq("user-2"), eq(principal)))
                    .thenReturn(new FollowUserResult.RequestAlreadyExists(existingRequest));

            graphQlTester
                    .document("""
                            mutation {
                              followUser(input: { userId: "user-2" }) {
                                __typename
                                ... on FollowRequestAlreadyExistsError {
                                  message
                                  requestId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("FollowRequestAlreadyExistsError")
                    .path("followUser.requestId")
                    .entity(String.class)
                    .isEqualTo("5");
        }
    }

    // =========================================================================
    // Mutation: unfollowUser
    // =========================================================================

    @Nested
    class UnfollowUser {

        @Test
        void success_wasMutualFollow_true_returnsUnfollowUserResponse() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser targetUser = buildUser("user-2", "targetuser");
            UserGraphQLDto targetUserDto = buildUserDto("user-2", "targetuser");
            Follow follow = buildFollow(10L, buildUser("user-1", "viewer"), targetUser);
            UnfollowResult unfollowResult = new UnfollowResult(follow, true);

            when(followService.unfollowUser(eq("user-2"), eq(principal))).thenReturn(Optional.of(unfollowResult));
            when(conversionService.convert(targetUser, UserGraphQLDto.class)).thenReturn(targetUserDto);

            graphQlTester
                    .document("""
                            mutation {
                              unfollowUser(input: { userId: "user-2" }) {
                                __typename
                                ... on UnfollowUserResponse {
                                  user {
                                    id
                                  }
                                  wasMutualFollow
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("unfollowUser.__typename")
                    .entity(String.class)
                    .isEqualTo("UnfollowUserResponse")
                    .path("unfollowUser.user.id")
                    .entity(String.class)
                    .isEqualTo("user-2")
                    .path("unfollowUser.wasMutualFollow")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }

        @Test
        void success_wasMutualFollow_false_returnsUnfollowUserResponse() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser targetUser = buildUser("user-2", "targetuser");
            UserGraphQLDto targetUserDto = buildUserDto("user-2", "targetuser");
            Follow follow = buildFollow(10L, buildUser("user-1", "viewer"), targetUser);
            UnfollowResult unfollowResult = new UnfollowResult(follow, false);

            when(followService.unfollowUser(eq("user-2"), eq(principal))).thenReturn(Optional.of(unfollowResult));
            when(conversionService.convert(targetUser, UserGraphQLDto.class)).thenReturn(targetUserDto);

            graphQlTester
                    .document("""
                            mutation {
                              unfollowUser(input: { userId: "user-2" }) {
                                __typename
                                ... on UnfollowUserResponse {
                                  user {
                                    id
                                  }
                                  wasMutualFollow
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("unfollowUser.__typename")
                    .entity(String.class)
                    .isEqualTo("UnfollowUserResponse")
                    .path("unfollowUser.user.id")
                    .entity(String.class)
                    .isEqualTo("user-2")
                    .path("unfollowUser.wasMutualFollow")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        @Test
        void notFollowing_idempotent_returnsUnfollowUserResponse() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser targetUser = buildUser("user-2", "targetuser");
            UserGraphQLDto targetUserDto = buildUserDto("user-2", "targetuser");

            when(followService.unfollowUser(eq("user-2"), eq(principal))).thenReturn(Optional.empty());
            when(playgroundUserService.getUserStrict(eq("user-2"), eq(principal)))
                    .thenReturn(targetUser);
            when(conversionService.convert(targetUser, UserGraphQLDto.class)).thenReturn(targetUserDto);

            graphQlTester
                    .document("""
                            mutation {
                              unfollowUser(input: { userId: "user-2" }) {
                                __typename
                                ... on UnfollowUserResponse {
                                  user {
                                    id
                                  }
                                  wasMutualFollow
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("unfollowUser.__typename")
                    .entity(String.class)
                    .isEqualTo("UnfollowUserResponse")
                    .path("unfollowUser.user.id")
                    .entity(String.class)
                    .isEqualTo("user-2")
                    .path("unfollowUser.wasMutualFollow")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        @Test
        void selfUnfollow_returnsSelfActionError() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            when(followService.unfollowUser(eq("user-1"), eq(principal)))
                    .thenThrow(new SelfActionException("Cannot unfollow yourself"));

            graphQlTester
                    .document("""
                            mutation {
                              unfollowUser(input: { userId: "user-1" }) {
                                __typename
                                ... on SelfActionError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("unfollowUser.__typename")
                    .entity(String.class)
                    .isEqualTo("SelfActionError")
                    .path("unfollowUser.message")
                    .entity(String.class)
                    .isEqualTo("Cannot unfollow yourself");
        }
    }

    // =========================================================================
    // Mutation: removeFollower
    // =========================================================================

    @Nested
    class RemoveFollower {

        @Test
        void success_returnsRemoveFollowerResponse() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            graphQlTester
                    .document("""
                            mutation {
                              removeFollower(input: { userId: "user-2" }) {
                                __typename
                                ... on RemoveFollowerResponse {
                                  userId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("removeFollower.__typename")
                    .entity(String.class)
                    .isEqualTo("RemoveFollowerResponse")
                    .path("removeFollower.userId")
                    .entity(String.class)
                    .isEqualTo("user-2");
        }

        @Test
        void selfRemove_returnsSelfActionError() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            when(followService.removeFollower(eq("user-1"), eq(principal)))
                    .thenThrow(new SelfActionException("Cannot remove yourself as a follower"));

            graphQlTester
                    .document("""
                            mutation {
                              removeFollower(input: { userId: "user-1" }) {
                                __typename
                                ... on SelfActionError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("removeFollower.__typename")
                    .entity(String.class)
                    .isEqualTo("SelfActionError")
                    .path("removeFollower.message")
                    .entity(String.class)
                    .isEqualTo("Cannot remove yourself as a follower");
        }
    }

    // =========================================================================
    // Mutation: blockUser
    // =========================================================================

    @Nested
    class BlockUser {

        @Test
        void success_returnsBlockUserResponse() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            graphQlTester
                    .document("""
                            mutation {
                              blockUser(input: { userId: "user-2" }) {
                                __typename
                                ... on BlockUserResponse {
                                  userId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("blockUser.__typename")
                    .entity(String.class)
                    .isEqualTo("BlockUserResponse")
                    .path("blockUser.userId")
                    .entity(String.class)
                    .isEqualTo("user-2");
        }

        @Test
        void selfBlock_returnsSelfActionError() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            when(followService.blockUser(eq("user-1"), eq(principal)))
                    .thenThrow(new SelfActionException("Cannot block yourself"));

            graphQlTester
                    .document("""
                            mutation {
                              blockUser(input: { userId: "user-1" }) {
                                __typename
                                ... on SelfActionError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("blockUser.__typename")
                    .entity(String.class)
                    .isEqualTo("SelfActionError")
                    .path("blockUser.message")
                    .entity(String.class)
                    .isEqualTo("Cannot block yourself");
        }

        @Test
        void userNotFound_returnsUserNotFoundError() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            when(followService.blockUser(eq("unknown-user"), eq(principal)))
                    .thenThrow(new ResourceNotFoundException("user", "id", "unknown-user"));

            graphQlTester
                    .document("""
                            mutation {
                              blockUser(input: { userId: "unknown-user" }) {
                                __typename
                                ... on UserNotFoundError {
                                  message
                                  userId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("blockUser.__typename")
                    .entity(String.class)
                    .isEqualTo("UserNotFoundError")
                    .path("blockUser.userId")
                    .entity(String.class)
                    .isEqualTo("unknown-user");
        }
    }

    // =========================================================================
    // Mutation: unblockUser
    // =========================================================================

    @Nested
    class UnblockUser {

        @Test
        void success_returnsUnblockUserResponse() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            graphQlTester
                    .document("""
                            mutation {
                              unblockUser(input: { userId: "user-2" }) {
                                __typename
                                ... on UnblockUserResponse {
                                  userId
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("unblockUser.__typename")
                    .entity(String.class)
                    .isEqualTo("UnblockUserResponse")
                    .path("unblockUser.userId")
                    .entity(String.class)
                    .isEqualTo("user-2");
        }

        @Test
        void blockNotFound_returnsBlockNotFoundError() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            doThrow(new ResourceNotFoundException("block", "userId", "user-2"))
                    .when(followService)
                    .unblockUser(eq("user-2"), eq(principal));

            graphQlTester
                    .document("""
                            mutation {
                              unblockUser(input: { userId: "user-2" }) {
                                __typename
                                ... on BlockNotFoundError {
                                  message
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("unblockUser.__typename")
                    .entity(String.class)
                    .isEqualTo("BlockNotFoundError");
        }
    }

    // =========================================================================
    // SchemaMapping: User.followers
    // =========================================================================

    @Nested
    class Followers {

        @Test
        void followers_returnsFollowConnection() {
            var principal = createPrincipal("viewer-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser targetUser = buildUser("user-2", "targetuser");
            UserGraphQLDto targetUserDto = buildUserDto("user-2", "targetuser");

            when(playgroundUserService.getUserStrict(eq("user-2"), any())).thenReturn(targetUser);
            when(conversionService.convert(targetUser, UserGraphQLDto.class)).thenReturn(targetUserDto);
            stubPublicVisibility("user-2");

            PlaygroundUser followerUser = buildUser("user-follower", "follower");
            Follow follow = buildFollow(1L, followerUser, targetUser);
            FollowGraphQLDto followDto = buildFollowDto(1L, "user-follower", "user-2");

            Window<Follow> window = Window.from(List.of(follow), ScrollPosition::offset, false);
            when(followService.getFollowers(eq("user-2"), any(), any())).thenReturn(window);
            when(conversionService.convert(follow, FollowGraphQLDto.class)).thenReturn(followDto);

            graphQlTester
                    .document("""
                            query {
                              user(input: { id: "user-2" }) {
                                followers(first: 10) {
                                  edges {
                                    cursor
                                    node {
                                      id
                                      createdDate
                                    }
                                  }
                                  pageInfo {
                                    hasNextPage
                                    hasPreviousPage
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("user.followers.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo("1")
                    .path("user.followers.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("user.followers.pageInfo.hasPreviousPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }
    }

    // =========================================================================
    // SchemaMapping: User.following
    // =========================================================================

    @Nested
    class Following {

        @Test
        void following_returnsFollowConnection() {
            var principal = createPrincipal("viewer-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser sourceUser = buildUser("user-1", "viewer");
            UserGraphQLDto sourceUserDto = buildUserDto("user-1", "viewer");

            when(playgroundUserService.getUserStrict(eq("user-1"), any())).thenReturn(sourceUser);
            when(conversionService.convert(sourceUser, UserGraphQLDto.class)).thenReturn(sourceUserDto);
            stubPublicVisibility("user-1");

            PlaygroundUser followingUser = buildUser("user-2", "targetuser");
            Follow follow = buildFollow(2L, sourceUser, followingUser);
            FollowGraphQLDto followDto = buildFollowDto(2L, "user-1", "user-2");

            Window<Follow> window = Window.from(List.of(follow), ScrollPosition::offset, false);
            when(followService.getFollowing(eq("user-1"), any(), any())).thenReturn(window);
            when(conversionService.convert(follow, FollowGraphQLDto.class)).thenReturn(followDto);

            graphQlTester
                    .document("""
                            query {
                              user(input: { id: "user-1" }) {
                                following(first: 10) {
                                  edges {
                                    cursor
                                    node {
                                      id
                                      createdDate
                                    }
                                  }
                                  pageInfo {
                                    hasNextPage
                                    hasPreviousPage
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("user.following.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo("2")
                    .path("user.following.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("user.following.pageInfo.hasPreviousPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }
    }

    // =========================================================================
    // BatchMapping: User.viewerFollowsUser
    // =========================================================================

    @Nested
    class ViewerFollowsUser {

        @Test
        void viewerFollowsUser_authenticated_returnsTrueForFollowedUsers() {
            var principal = createPrincipal("viewer-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser targetUser = buildUser("user-2", "targetuser");
            UserGraphQLDto targetUserDto = buildUserDto("user-2", "targetuser");

            when(playgroundUserService.getUserStrict(eq("user-2"), any())).thenReturn(targetUser);
            when(conversionService.convert(targetUser, UserGraphQLDto.class)).thenReturn(targetUserDto);
            stubPublicVisibility("user-2");
            when(followService.filterFollowing(eq("viewer-1"), any())).thenReturn(Set.of("user-2"));
            when(followService.filterFollowers(eq("viewer-1"), any())).thenReturn(Set.of());
            when(followService.batchCountFollowers(any())).thenReturn(Map.of("user-2", 1L));
            when(followService.batchCountFollowing(any())).thenReturn(Map.of("user-2", 0L));

            graphQlTester
                    .document("""
                            query {
                              user(input: { id: "user-2" }) {
                                id
                                viewerFollowsUser
                              }
                            }
                            """)
                    .execute()
                    .path("user.id")
                    .entity(String.class)
                    .isEqualTo("user-2")
                    .path("user.viewerFollowsUser")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }
    }

    // =========================================================================
    // BatchMapping: User.userFollowsViewer
    // =========================================================================

    @Nested
    class UserFollowsViewer {

        @Test
        void userFollowsViewer_authenticated_returnsTrueForFollowers() {
            var principal = createPrincipal("viewer-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser targetUser = buildUser("user-2", "targetuser");
            UserGraphQLDto targetUserDto = buildUserDto("user-2", "targetuser");

            when(playgroundUserService.getUserStrict(eq("user-2"), any())).thenReturn(targetUser);
            when(conversionService.convert(targetUser, UserGraphQLDto.class)).thenReturn(targetUserDto);
            stubPublicVisibility("user-2");
            when(followService.filterFollowing(eq("viewer-1"), any())).thenReturn(Set.of());
            when(followService.filterFollowers(eq("viewer-1"), any())).thenReturn(Set.of("user-2"));
            when(followService.batchCountFollowers(any())).thenReturn(Map.of("user-2", 5L));
            when(followService.batchCountFollowing(any())).thenReturn(Map.of("user-2", 3L));

            graphQlTester
                    .document("""
                            query {
                              user(input: { id: "user-2" }) {
                                id
                                userFollowsViewer
                              }
                            }
                            """)
                    .execute()
                    .path("user.id")
                    .entity(String.class)
                    .isEqualTo("user-2")
                    .path("user.userFollowsViewer")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }
    }

    // =========================================================================
    // BatchMapping: User.followerCount
    // =========================================================================

    @Nested
    class FollowerCount {

        @Test
        void followerCount_returnsCountForUser() {
            var principal = createPrincipal("viewer-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser targetUser = buildUser("user-2", "targetuser");
            UserGraphQLDto targetUserDto = buildUserDto("user-2", "targetuser");

            when(playgroundUserService.getUserStrict(eq("user-2"), any())).thenReturn(targetUser);
            when(conversionService.convert(targetUser, UserGraphQLDto.class)).thenReturn(targetUserDto);
            stubPublicVisibility("user-2");
            when(followService.filterFollowing(eq("viewer-1"), any())).thenReturn(Set.of());
            when(followService.filterFollowers(eq("viewer-1"), any())).thenReturn(Set.of());
            when(followService.batchCountFollowers(any())).thenReturn(Map.of("user-2", 42L));
            when(followService.batchCountFollowing(any())).thenReturn(Map.of("user-2", 7L));

            graphQlTester
                    .document("""
                            query {
                              user(input: { id: "user-2" }) {
                                id
                                followerCount
                              }
                            }
                            """)
                    .execute()
                    .path("user.id")
                    .entity(String.class)
                    .isEqualTo("user-2")
                    .path("user.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(42);
        }
    }

    // =========================================================================
    // BatchMapping: User.followingCount
    // =========================================================================

    @Nested
    class FollowingCount {

        @Test
        void followingCount_returnsCountForUser() {
            var principal = createPrincipal("viewer-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser targetUser = buildUser("user-2", "targetuser");
            UserGraphQLDto targetUserDto = buildUserDto("user-2", "targetuser");

            when(playgroundUserService.getUserStrict(eq("user-2"), any())).thenReturn(targetUser);
            when(conversionService.convert(targetUser, UserGraphQLDto.class)).thenReturn(targetUserDto);
            stubPublicVisibility("user-2");
            when(followService.filterFollowing(eq("viewer-1"), any())).thenReturn(Set.of());
            when(followService.filterFollowers(eq("viewer-1"), any())).thenReturn(Set.of());
            when(followService.batchCountFollowers(any())).thenReturn(Map.of("user-2", 0L));
            when(followService.batchCountFollowing(any())).thenReturn(Map.of("user-2", 15L));

            graphQlTester
                    .document("""
                            query {
                              user(input: { id: "user-2" }) {
                                id
                                followingCount
                              }
                            }
                            """)
                    .execute()
                    .path("user.id")
                    .entity(String.class)
                    .isEqualTo("user-2")
                    .path("user.followingCount")
                    .entity(Integer.class)
                    .isEqualTo(15);
        }
    }

    // =========================================================================
    // BatchMapping: CurrentUser.followerCount / followingCount
    // =========================================================================

    @Nested
    class CurrentUserFollowCounts {

        @Test
        void returnsCountsForCurrentUser() {
            var principal = createPrincipal("current-user-id");
            setAuthentication(principal);

            PlaygroundUser user = buildUser("current-user-id", "testuser");
            when(playgroundUserService.getUserStrict(eq("current-user-id"), eq(principal)))
                    .thenReturn(user);
            when(followService.batchCountFollowers(any())).thenReturn(Map.of("current-user-id", 25L));
            when(followService.batchCountFollowing(any())).thenReturn(Map.of("current-user-id", 10L));

            graphQlTester
                    .document("""
                            query {
                              me {
                                id
                                followerCount
                                followingCount
                              }
                            }
                            """)
                    .execute()
                    .path("me.id")
                    .entity(String.class)
                    .isEqualTo("current-user-id")
                    .path("me.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(25)
                    .path("me.followingCount")
                    .entity(Integer.class)
                    .isEqualTo(10);
        }

        @Test
        void returnsZeroWhenNoCounts() {
            var principal = createPrincipal("current-user-id");
            setAuthentication(principal);

            PlaygroundUser user = buildUser("current-user-id", "testuser");
            when(playgroundUserService.getUserStrict(eq("current-user-id"), eq(principal)))
                    .thenReturn(user);
            when(followService.batchCountFollowers(any())).thenReturn(Map.of());
            when(followService.batchCountFollowing(any())).thenReturn(Map.of());

            graphQlTester
                    .document("""
                            query {
                              me {
                                id
                                followerCount
                                followingCount
                              }
                            }
                            """)
                    .execute()
                    .path("me.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(0)
                    .path("me.followingCount")
                    .entity(Integer.class)
                    .isEqualTo(0);
        }
    }
}
