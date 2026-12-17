package com.wilton.playground.common.graphql;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.configuration.api.exception.GraphQLExceptionAdvice;
import com.wilton.playground.configuration.graphql.GraphQLConfig;
import com.wilton.playground.configuration.graphql.ResultUnionTypeResolverConfiguration;
import com.wilton.playground.configuration.security.PlaygroundPrincipalJwtAuthenticationConverter;
import com.wilton.playground.user.config.HiddenUserConfiguration;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.service.BlockedUserContextImpl;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.graphql.test.tester.WebGraphQlTester;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@Import({
    GraphQLConfig.class,
    ResultUnionTypeResolverConfiguration.class,
    TestGraphQlConfiguration.class,
    GraphQLExceptionAdvice.class,
    HiddenUsers.class,
    HiddenUserConfiguration.class
})
@TestPropertySource(properties = "playground.hidden-user.handle-hmac-key=graphql-slice-test-hidden-user-key-0123456789")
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
        when(blockedUserContextFactory.create(any(Long.class)))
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

    protected void stubNoBlockedUsers(Long principalId) {
        when(userBlockRepository.findCounterpartIdsOf(principalId)).thenReturn(Set.of());
    }

    protected void stubBlockedUser(Long principalId, Long blockedUserId) {
        when(userBlockRepository.findCounterpartIdsOf(principalId)).thenReturn(Set.of(blockedUserId));
    }
}
