package com.wilton.playground.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;

class SecurityUtilExtractPrincipalTest {

    @Mock
    private JwtDecoder jwtDecoder;

    @Mock
    private Converter<Jwt, AbstractAuthenticationToken> converter;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    private PlaygroundPrincipal createPrincipal(String userId) {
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

    private Jwt buildJwt(String subject, Instant expiresAt) {
        Jwt.Builder builder = Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .subject(subject)
                .claim("preferred_username", "testuser")
                .claim("email", "test@example.com")
                .claim("given_name", "Test")
                .claim("family_name", "User");
        if (expiresAt != null) {
            builder.expiresAt(expiresAt);
        }
        return builder.build();
    }

    @Nested
    class ExtractAuthenticationResult {

        @Test
        void returnsAuthenticationResultWithPrincipalAndExpiry() {
            Instant expiry = Instant.now().plusSeconds(3600);
            Jwt jwt = buildJwt("user-1", expiry);
            PlaygroundPrincipal principal = createPrincipal("user-1");

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities()));

            Optional<AuthenticationResult> result =
                    SecurityUtil.extractAuthenticationResult("Bearer test-token", jwtDecoder, converter);

            assertThat(result).isPresent();
            assertThat(result.get().principal()).isEqualTo(principal);
            assertThat(result.get().tokenExpiry()).isEqualTo(expiry);
        }

        @Test
        void returnsAuthenticationResultWithNullExpiryWhenJwtHasNoExp() {
            Jwt jwt = buildJwt("user-1", null);
            PlaygroundPrincipal principal = createPrincipal("user-1");

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities()));

            Optional<AuthenticationResult> result =
                    SecurityUtil.extractAuthenticationResult("Bearer test-token", jwtDecoder, converter);

            assertThat(result).isPresent();
            assertThat(result.get().principal()).isEqualTo(principal);
            assertThat(result.get().tokenExpiry()).isNull();
        }

        @Test
        void returnsEmptyOnInvalidToken() {
            when(jwtDecoder.decode(any())).thenThrow(new JwtException("invalid"));

            Optional<AuthenticationResult> result =
                    SecurityUtil.extractAuthenticationResult("Bearer bad-token", jwtDecoder, converter);

            assertThat(result).isEmpty();
        }

        @Test
        void returnsEmptyOnBlankToken() {
            Optional<AuthenticationResult> result = SecurityUtil.extractAuthenticationResult("", jwtDecoder, converter);

            assertThat(result).isEmpty();
        }

        @Test
        void returnsEmptyWhenConverterReturnsNonPlaygroundPrincipal() {
            Instant expiry = Instant.now().plusSeconds(3600);
            Jwt jwt = buildJwt("user-1", expiry);

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken("not-a-playground-principal", null));

            Optional<AuthenticationResult> result =
                    SecurityUtil.extractAuthenticationResult("Bearer test-token", jwtDecoder, converter);

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class LegacyExtractPrincipalFromToken {

        @Test
        void stillReturnsPrincipal() {
            Instant expiry = Instant.now().plusSeconds(3600);
            Jwt jwt = buildJwt("user-1", expiry);
            PlaygroundPrincipal principal = createPrincipal("user-1");

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities()));

            Optional<PlaygroundPrincipal> result =
                    SecurityUtil.extractPrincipalFromToken("Bearer test-token", jwtDecoder, converter);

            assertThat(result).contains(principal);
        }

        @Test
        void returnsEmptyOnInvalidToken() {
            when(jwtDecoder.decode(any())).thenThrow(new JwtException("invalid"));

            Optional<PlaygroundPrincipal> result =
                    SecurityUtil.extractPrincipalFromToken("Bearer bad-token", jwtDecoder, converter);

            assertThat(result).isEmpty();
        }
    }
}
