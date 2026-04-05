package com.wilton.playground.common.graphql;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.configuration.api.exception.GraphQLExceptionAdvice;
import com.wilton.playground.configuration.graphql.GraphQLConfig;
import com.wilton.playground.configuration.graphql.ResultUnionTypeResolverConfiguration;
import com.wilton.playground.configuration.security.PlaygroundPrincipalJwtAuthenticationConverter;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.UserBlock;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.service.BlockedUserContextImpl;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
    protected UserBlockRepository userBlockRepository;

    @MockitoBean
    private BlockedUserContext.Factory blockedUserContextFactory;

    @BeforeEach
    void setUpBlockedUserContextFactory() {
        when(blockedUserContextFactory.create(any(String.class)))
                .thenAnswer(invocation -> new BlockedUserContextImpl(invocation.getArgument(0), userBlockRepository));
    }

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
     * Stubs the userBlockRepository to return no blocked users for the given principal.
     */
    protected void stubNoBlockedUsers(String principalId) {
        when(userBlockRepository.findByBlockerIdOrBlockedId(
                        eq(principalId), eq(principalId), any(ScrollPosition.class), any(Limit.class), any(Sort.class)))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
    }

    /**
     * Stubs the userBlockRepository to indicate that the principal has blocked the given user
     * (or vice-versa), so that {@link com.wilton.playground.common.security.BlockedUserContext}
     * reports the user as blocked.
     */
    protected void stubBlockedUser(String principalId, String blockedUserId) {
        PlaygroundUser blocker = new PlaygroundUser();
        blocker.setId(principalId);
        PlaygroundUser blocked = new PlaygroundUser();
        blocked.setId(blockedUserId);
        UserBlock block = new UserBlock();
        block.setBlocker(blocker);
        block.setBlocked(blocked);
        when(userBlockRepository.findByBlockerIdOrBlockedId(
                        eq(principalId), eq(principalId), any(ScrollPosition.class), any(Limit.class), any(Sort.class)))
                .thenReturn(Window.from(List.of(block), ScrollPosition::offset, false));
    }
}
