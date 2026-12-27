package com.wilton.playground.configuration.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class PlaygroundPrincipalJwtAuthenticationConverterTest {

    private static final String SUB = "kc-sub-1";
    private static final String STORED_EMAIL = "Alice@Example.com";

    @Mock
    private PlaygroundUserService playgroundUserService;

    private PlaygroundPrincipalJwtAuthenticationConverter converter;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        converter = new PlaygroundPrincipalJwtAuthenticationConverter(playgroundUserService);

        PlaygroundUser user = userWithEmail(STORED_EMAIL);
        when(playgroundUserService.getByKeycloakSub(SUB)).thenReturn(Optional.of(user));
        when(playgroundUserService.syncWithToken(eq(user), any())).thenReturn(user);
    }

    private PlaygroundUser userWithEmail(String email) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(1L);
        user.setKeycloakSub(SUB);
        user.setUsername("alice");
        user.setEmail(email);
        return user;
    }

    private Jwt jwt(String email, boolean emailVerified) {
        return Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject(SUB)
                .claim("preferred_username", "alice")
                .claim("email", email)
                .claim("email_verified", emailVerified)
                .claim("resource_access", Map.of("playground", Map.of("roles", List.of("user"))))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
    }

    private Set<String> authorityNames(AbstractAuthenticationToken token) {
        return token.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
    }

    @Test
    void verifiedClaimAndMatchingStoredEmail_grantsEmailVerified() {
        AbstractAuthenticationToken token = converter.convert(jwt("alice@example.com", true));

        assertThat(authorityNames(token)).contains(SecurityConstants.EMAIL_VERIFIED_AUTHORITY);
        PlaygroundPrincipal principal = (PlaygroundPrincipal) token.getPrincipal();
        assertThat(principal.authorities())
                .extracting(GrantedAuthority::getAuthority)
                .contains(SecurityConstants.EMAIL_VERIFIED_AUTHORITY);
        assertThat(principal.withEmptyAttributes().authorities())
                .extracting(GrantedAuthority::getAuthority)
                .contains(SecurityConstants.EMAIL_VERIFIED_AUTHORITY);
    }

    @Test
    void verifiedClaimWithDifferentStoredEmail_noAuthority() {
        AbstractAuthenticationToken token = converter.convert(jwt("someone-else@example.com", true));

        assertThat(authorityNames(token)).doesNotContain(SecurityConstants.EMAIL_VERIFIED_AUTHORITY);
    }

    @Test
    void newVerifiedEmail_isOnThePrincipalOfTheSameRequest_withTheStanding() {
        PlaygroundUser synced = userWithEmail("new@example.com");
        when(playgroundUserService.syncWithToken(any(), any())).thenReturn(synced);

        AbstractAuthenticationToken token = converter.convert(jwt("new@example.com", true));

        assertThat(((PlaygroundPrincipal) token.getPrincipal()).email()).isEqualTo("new@example.com");
        assertThat(authorityNames(token)).contains(SecurityConstants.EMAIL_VERIFIED_AUTHORITY);
    }

    @Test
    void unverifiedClaim_noAuthority() {
        AbstractAuthenticationToken token = converter.convert(jwt("alice@example.com", false));

        assertThat(authorityNames(token)).doesNotContain(SecurityConstants.EMAIL_VERIFIED_AUTHORITY);
    }

    @Test
    void tokenWithoutResourceAccess_addsNoRolesToTheUserRole() {
        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject(SUB)
                .claim("preferred_username", "alice")
                .claim("email", "alice@example.com")
                .claim("email_verified", false)
                .build();

        assertThat(authorityNames(converter.convert(token))).containsExactly(SecurityConstants.ROLE_PREFIX + "USER");
    }

    @Test
    void emailVerifiedAuthority_isNotACerbosRole() {
        AbstractAuthenticationToken token = converter.convert(jwt("alice@example.com", true));
        PlaygroundPrincipal principal = (PlaygroundPrincipal) token.getPrincipal();

        PermissionPrincipal permissionPrincipal = SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal);

        assertThat(permissionPrincipal.getRoles()).containsExactlyInAnyOrder("user");
    }
}
