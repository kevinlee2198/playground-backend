package com.wilton.playground.common.graphql;

import com.wilton.playground.common.security.PlaygroundPrincipalJwtAuthenticationConverter;
import com.wilton.playground.configuration.graphql.GraphQLConfig;
import com.wilton.playground.configuration.graphql.ResultUnionTypeResolverConfiguration;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.graphql.test.tester.WebGraphQlTester;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@Import({GraphQLConfig.class, ResultUnionTypeResolverConfiguration.class, TestGraphQlConfiguration.class})
public abstract class AbstractGraphQlTest {

    @Autowired
    protected WebGraphQlTester graphQlTester;

    @MockitoBean
    @SuppressWarnings("unused")
    private PlaygroundPrincipalJwtAuthenticationConverter jwtAuthenticationConverter;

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
}
