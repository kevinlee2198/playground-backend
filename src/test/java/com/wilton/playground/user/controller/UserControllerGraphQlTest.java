package com.wilton.playground.user.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UpdateUserRequest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({UserController.class, UserPreferencesController.class})
class UserControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private PlayerService playerService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private UserPreferencesService userPreferencesService;

    @MockitoBean
    private FollowRepository followRepository;

    @MockitoBean
    private UserPreferencesRepository userPreferencesRepository;

    private void stubPublicVisibility(String userId) {
        UserPreferences prefs = new UserPreferences();
        prefs.setProfileVisibility(ProfileVisibility.PUBLIC);
        when(userPreferencesService.getByUserId(userId)).thenReturn(prefs);
        when(userPreferencesService.isProfileVisibleTo(eq(prefs), any(), eq(userId)))
                .thenReturn(true);
    }

    // =========================================================================
    // Query: user (by ID)
    // =========================================================================

    @Test
    void user_byId_returnsUser() {
        var principal = createPrincipal("viewer-1");
        setAuthentication(principal);

        PlaygroundUser user = new PlaygroundUser();
        user.setId("uid1");
        user.setUsername("testuser");

        UserGraphQLDto dto = new UserGraphQLDto();
        dto.setId("uid1");
        dto.setUsername("testuser");
        dto.setFirstName("Alice");
        dto.setLastName("Smith");
        dto.setDisplayName("Alice Smith");

        when(playgroundUserService.getUserStrict(eq("uid1"), any())).thenReturn(user);
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);
        stubPublicVisibility("uid1");
        stubNoBlockedUsers("viewer-1");

        graphQlTester
                .document("""
                        query {
                          user(input: { id: "uid1" }) {
                            id
                            username
                            firstName
                            lastName
                          }
                        }
                        """)
                .execute()
                .path("user.id")
                .entity(String.class)
                .isEqualTo("uid1")
                .path("user.username")
                .entity(String.class)
                .isEqualTo("testuser")
                .path("user.firstName")
                .entity(String.class)
                .isEqualTo("Alice")
                .path("user.lastName")
                .entity(String.class)
                .isEqualTo("Smith");
    }

    // =========================================================================
    // Query: user (by username)
    // =========================================================================

    @Test
    void user_byUsername_returnsUser() {
        var principal = createPrincipal("viewer-2");
        setAuthentication(principal);

        PlaygroundUser user = new PlaygroundUser();
        user.setId("uid2");
        user.setUsername("janedoe");

        UserGraphQLDto dto = new UserGraphQLDto();
        dto.setId("uid2");
        dto.setUsername("janedoe");
        dto.setFirstName("Jane");
        dto.setLastName("Doe");
        dto.setDisplayName("Jane Doe");

        when(playgroundUserService.getUserByUsernameStrict(eq("janedoe"), any()))
                .thenReturn(user);
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);
        stubPublicVisibility("uid2");
        stubNoBlockedUsers("viewer-2");

        graphQlTester
                .document("""
                        query {
                          user(input: { username: "janedoe" }) {
                            id
                            username
                            firstName
                          }
                        }
                        """)
                .execute()
                .path("user.id")
                .entity(String.class)
                .isEqualTo("uid2")
                .path("user.username")
                .entity(String.class)
                .isEqualTo("janedoe")
                .path("user.firstName")
                .entity(String.class)
                .isEqualTo("Jane");
    }

    // =========================================================================
    // Query: user (blocked)
    // =========================================================================

    @Test
    void user_returnsNull_whenBlocked() {
        var principal = createPrincipal("viewer-3");
        setAuthentication(principal);

        PlaygroundUser user = new PlaygroundUser();
        user.setId("blocked-user");

        UserGraphQLDto dto = new UserGraphQLDto();
        dto.setId("blocked-user");
        dto.setUsername("blockeduser");
        dto.setFirstName("Blocked");
        dto.setLastName("Person");
        dto.setDisplayName("Blocked Person");

        when(playgroundUserService.getUserStrict(eq("blocked-user"), any())).thenReturn(user);
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);
        stubBlockedUser("viewer-3", "blocked-user");

        graphQlTester.document("""
                        query {
                          user(input: { id: "blocked-user" }) {
                            id
                            username
                          }
                        }
                        """).execute().path("user").valueIsNull();
    }

    // =========================================================================
    // Query: user (PRIVATE profile)
    // =========================================================================

    @Test
    void user_privateProfile_returnsPartialUser() {
        var principal = createPrincipal("viewer-4");
        setAuthentication(principal);

        PlaygroundUser user = new PlaygroundUser();
        user.setId("private-user");
        user.setUsername("privateuser");

        UserGraphQLDto dto = new UserGraphQLDto();
        dto.setId("private-user");
        dto.setUsername("privateuser");
        dto.setDisplayName("Private Person");
        dto.setFirstName("Private");
        dto.setLastName("Person");
        dto.setBiography("A private biography");

        UserPreferences privatePrefs = new UserPreferences();
        privatePrefs.setProfileVisibility(ProfileVisibility.PRIVATE);

        PlaygroundUser prefUser = new PlaygroundUser();
        prefUser.setId("private-user");
        privatePrefs.setPlaygroundUser(prefUser);

        when(playgroundUserService.getUserStrict(eq("private-user"), any())).thenReturn(user);
        when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);
        when(userPreferencesService.getByUserId("private-user")).thenReturn(privatePrefs);
        when(userPreferencesService.isProfileVisibleTo(eq(privatePrefs), any(), eq("private-user")))
                .thenReturn(false);
        when(userPreferencesRepository.findByPlaygroundUserIdIn(any())).thenReturn(List.of(privatePrefs));
        stubNoBlockedUsers("viewer-4");

        graphQlTester
                .document("""
                        query {
                          user(input: { id: "private-user" }) {
                            username
                            displayName
                            profileVisibility
                            firstName
                            lastName
                            biography
                          }
                        }
                        """)
                .execute()
                .path("user.username")
                .entity(String.class)
                .isEqualTo("privateuser")
                .path("user.displayName")
                .entity(String.class)
                .isEqualTo("Private Person")
                .path("user.profileVisibility")
                .entity(String.class)
                .isEqualTo("PRIVATE")
                .path("user.firstName")
                .valueIsNull()
                .path("user.lastName")
                .valueIsNull()
                .path("user.biography")
                .valueIsNull();
    }

    // =========================================================================
    // Query: me
    // =========================================================================

    @Test
    void me_returnsCurrentUser() {
        var principal = createPrincipal("current-user-id");
        setAuthentication(principal);

        PlaygroundUser user = new PlaygroundUser();
        user.setId("current-user-id");
        user.setUsername("testuser");
        user.setFirstName("Test");
        user.setLastName("User");
        user.setDisplayName("Test User");
        user.setBiography("A biography");

        when(playgroundUserService.getUserStrict(eq("current-user-id"), eq(principal)))
                .thenReturn(user);

        graphQlTester
                .document("""
                        query {
                          me {
                            id
                            username
                            email
                            biography
                          }
                        }
                        """)
                .execute()
                .path("me.id")
                .entity(String.class)
                .isEqualTo("current-user-id")
                .path("me.username")
                .entity(String.class)
                .isEqualTo("testuser")
                .path("me.email")
                .entity(String.class)
                .isEqualTo("test@example.com")
                .path("me.biography")
                .entity(String.class)
                .isEqualTo("A biography");
    }

    // =========================================================================
    // Mutation: updateUser
    // =========================================================================

    @Test
    void updateUser_returnsBiography() {
        var principal = createPrincipal("current-user-id");
        setAuthentication(principal);

        PlaygroundUser updatedUser = new PlaygroundUser();
        updatedUser.setId("current-user-id");
        updatedUser.setBiography("Updated biography");

        when(conversionService.convert(any(), eq(UpdateUserRequest.class))).thenReturn(null);
        when(playgroundUserService.updateUser(any(), eq(principal))).thenReturn(updatedUser);

        graphQlTester
                .document("""
                        mutation {
                          updateUser(input: { biography: "Updated biography" }) {
                            ... on UpdateUserResponse {
                              user {
                                id
                                biography
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("updateUser.user.id")
                .entity(String.class)
                .isEqualTo("current-user-id")
                .path("updateUser.user.biography")
                .entity(String.class)
                .isEqualTo("Updated biography");
    }

    // =========================================================================
    // Query: searchUsers
    // =========================================================================

    @Test
    void searchUsers_returnsResults() {
        var principal = createPrincipal("searcher-1");
        setAuthentication(principal);

        PlaygroundUser user1 = new PlaygroundUser();
        user1.setId("result-1");

        PlaygroundUser user2 = new PlaygroundUser();
        user2.setId("result-2");

        UserGraphQLDto dto1 = new UserGraphQLDto();
        dto1.setId("result-1");
        dto1.setUsername("alice");
        dto1.setFirstName("Alice");
        dto1.setLastName("Smith");
        dto1.setDisplayName("Alice Smith");

        UserGraphQLDto dto2 = new UserGraphQLDto();
        dto2.setId("result-2");
        dto2.setUsername("alicia");
        dto2.setFirstName("Alicia");
        dto2.setLastName("Jones");
        dto2.setDisplayName("Alicia Jones");

        Window<PlaygroundUser> userWindow = Window.from(List.of(user1, user2), ScrollPosition::offset, false);

        when(playgroundUserService.searchUsers(eq("ali"), any(), any(), any())).thenReturn(userWindow);
        when(conversionService.convert(eq(user1), eq(UserGraphQLDto.class))).thenReturn(dto1);
        when(conversionService.convert(eq(user2), eq(UserGraphQLDto.class))).thenReturn(dto2);

        graphQlTester
                .document("""
                        query {
                          searchUsers(input: { query: "ali" }, first: 10) {
                            edges {
                              cursor
                              node {
                                id
                                username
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
                .path("searchUsers.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("result-1")
                .path("searchUsers.edges[0].node.username")
                .entity(String.class)
                .isEqualTo("alice")
                .path("searchUsers.edges[1].node.id")
                .entity(String.class)
                .isEqualTo("result-2")
                .path("searchUsers.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }
}
