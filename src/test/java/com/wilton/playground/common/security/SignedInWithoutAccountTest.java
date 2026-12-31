package com.wilton.playground.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;

class SignedInWithoutAccountTest {

    private static final Jwt TOKEN = Jwt.withTokenValue("a-token")
            .header("alg", "none")
            .subject("a-subject")
            .build();

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void theResourceServerLetsTheRequestThrough_asNobodyWhoIsSignedIn() throws Exception {
        Authentication authentication = authenticationBehindTheResourceServer();

        assertThat(authentication)
                .isInstanceOfSatisfying(
                        SignedInWithoutAccount.class,
                        person -> assertThat(person.getToken()).isSameAs(TOKEN));
        assertThat(AuthenticatedAuthorizationManager.authenticated()
                        .authorize(() -> authentication, new Object())
                        .isGranted())
                .isFalse();
    }

    @Test
    void itsText_namesNeitherTheTokenNorItsPerson() {
        assertThat(new SignedInWithoutAccount(TOKEN).toString()).doesNotContain("a-token", "a-subject");
    }

    private static Authentication authenticationBehindTheResourceServer() throws Exception {
        JwtAuthenticationProvider provider = new JwtAuthenticationProvider(_ -> TOKEN);
        provider.setJwtAuthenticationConverter(SignedInWithoutAccount::new);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/graphql");
        request.addHeader("Authorization", "Bearer a-token");
        AtomicReference<Authentication> seen = new AtomicReference<>();

        new BearerTokenAuthenticationFilter(new ProviderManager(provider))
                .doFilter(
                        request,
                        new MockHttpServletResponse(),
                        (_, _) -> seen.set(SecurityContextHolder.getContext().getAuthentication()));

        return seen.get();
    }
}
