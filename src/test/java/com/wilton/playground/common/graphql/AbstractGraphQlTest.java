package com.wilton.playground.common.graphql;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipalJwtAuthenticationConverter;
import com.wilton.playground.configuration.api.exception.GraphQLExceptionAdvice;
import com.wilton.playground.configuration.graphql.GraphQLConfig;
import com.wilton.playground.configuration.graphql.ResultUnionTypeResolverConfiguration;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FriendshipRepository;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.test.tester.WebGraphQlTester;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@Import({
    GraphQLConfig.class,
    ResultUnionTypeResolverConfiguration.class,
    TestGraphQlConfiguration.class,
    GraphQLExceptionAdvice.class
})
public abstract class AbstractGraphQlTest {

    @Autowired
    protected WebGraphQlTester graphQlTester;

    @MockitoBean
    @SuppressWarnings("unused")
    private PlaygroundPrincipalJwtAuthenticationConverter jwtAuthenticationConverter;

    @MockitoBean
    protected FriendshipRepository friendshipRepository;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    protected void setAuthentication(PlaygroundPrincipal principal) {
        var auth = new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    protected PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-USER")),
                Locale.US);
    }

    /**
     * Stubs the friendshipRepository to return no blocked users for the given principal.
     */
    protected void stubNoBlockedUsers(String principalId) {
        stubBlockedFriendships(principalId, List.of());
    }

    /**
     * Stubs the friendshipRepository to return a single blocked relationship between
     * the principal and the specified user.
     */
    protected void stubBlockedUser(String principalId, String blockedUserId) {
        Friendship friendship = buildBlockedFriendship(principalId, blockedUserId);
        stubBlockedFriendships(principalId, List.of(friendship));
    }

    protected Friendship buildBlockedFriendship(String requesterId, String addresseeId) {
        PlaygroundUser requester = new PlaygroundUser();
        requester.setId(requesterId);
        PlaygroundUser addressee = new PlaygroundUser();
        addressee.setId(addresseeId);
        Friendship friendship = new Friendship();
        friendship.setRequester(requester);
        friendship.setAddressee(addressee);
        friendship.setFriendshipStatus(FriendshipStatus.BLOCKED);
        return friendship;
    }

    private void stubBlockedFriendships(String principalId, List<Friendship> friendships) {
        when(friendshipRepository.findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
                        eq(principalId),
                        eq(FriendshipStatus.BLOCKED),
                        eq(principalId),
                        eq(FriendshipStatus.BLOCKED),
                        any(ScrollPosition.class),
                        any(Limit.class),
                        any(Sort.class)))
                .thenReturn(Window.from(friendships, ScrollPosition::offset, false));
    }
}
