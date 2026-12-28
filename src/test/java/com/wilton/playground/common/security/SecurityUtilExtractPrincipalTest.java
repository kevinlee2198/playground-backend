package com.wilton.playground.common.security;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.test.TestConstants;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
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
            PlaygroundPrincipal principal = TestConstants.principal(1L);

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
            PlaygroundPrincipal principal = TestConstants.principal(1L);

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
        @ExtendWith(OutputCaptureExtension.class)
        void returnsEmptyOnInvalidToken_andLogsWhyWithoutTheMessage(CapturedOutput output) {
            when(jwtDecoder.decode(any())).thenThrow(new BadJwtException("leaked-marker"));

            Optional<AuthenticationResult> result =
                    SecurityUtil.extractAuthenticationResult("Bearer bad-token", jwtDecoder, converter);

            assertThat(result).isEmpty();
            assertThat(output.getAll()).contains("BadJwtException").doesNotContain("leaked-marker");
        }

        @Test
        @ExtendWith(OutputCaptureExtension.class)
        void aTokenThatCannotBeRead_leavesNoPartOfItInTheLog(CapturedOutput output) {
            String header = Base64.getUrlEncoder().withoutPadding().encodeToString("leaked-marker".getBytes(UTF_8));
            JwtDecoder decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(new byte[32], "HmacSHA256"))
                    .build();

            assertThat(SecurityUtil.extractAuthenticationResult(header + ".e30.e30", decoder, converter))
                    .isEmpty();
            assertThat(output.getAll()).contains("Exception").doesNotContain("leaked-marker", header);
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
}
