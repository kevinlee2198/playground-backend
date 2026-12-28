package com.wilton.playground.configuration.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.configuration.properties.PlaygroundSecurityProperties;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class PlaygroundPrincipalJwtAuthenticationConverterTest {

    private static final String SUB = "kc-sub-1";
    private static final String STORED_EMAIL = "Alice@Example.com";
    private static final String CLIENT_ID = "playground";
    private static final String USER_ROLE = SecurityConstants.ROLE_PREFIX + "USER";
    private static final String STAFF_ROLE = SecurityConstants.ROLE_PREFIX + "STAFF";

    @Mock
    private PlaygroundUserService playgroundUserService;

    private PlaygroundPrincipalJwtAuthenticationConverter converter;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        converter = new PlaygroundPrincipalJwtAuthenticationConverter(
                playgroundUserService, new PlaygroundSecurityProperties(CLIENT_ID));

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
        return jwt(email, emailVerified, Map.of(CLIENT_ID, Map.of("roles", List.of("user"))));
    }

    private Jwt jwt(String email, boolean emailVerified, Object resourceAccess) {
        return Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject(SUB)
                .claim("preferred_username", "alice")
                .claim("email", email)
                .claim("email_verified", emailVerified)
                .claim("resource_access", resourceAccess)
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

        assertThat(authorityNames(converter.convert(token))).containsExactly(USER_ROLE);
    }

    @Test
    void staffOfThisAppsOwnClient_isStaff() {
        Jwt token = jwtWithResourceAccess(Map.of(CLIENT_ID, Map.of("roles", List.of("offline", "staff"))));

        assertThat(authorityNames(converter.convert(token))).containsExactlyInAnyOrder(USER_ROLE, STAFF_ROLE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"system", "SYSTEM", "admin", "STAFF", "anonymous"})
    void aRoleTheAppDoesNotReadFromTokens_addsNothingToTheUserRole(String role) {
        Jwt token = jwtWithResourceAccess(Map.of(CLIENT_ID, Map.of("roles", List.of(role))));

        assertThat(authorityNames(converter.convert(token))).containsExactly(USER_ROLE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"system", "SYSTEM", "admin", "staff"})
    void aRoleOfAnotherClient_addsNothingToTheUserRole(String role) {
        Jwt token = jwtWithResourceAccess(
                Map.of(CLIENT_ID, Map.of("roles", List.of("user")), "another-client", Map.of("roles", List.of(role))));

        assertThat(authorityNames(converter.convert(token))).containsExactly(USER_ROLE);
    }

    @ParameterizedTest
    @MethodSource("misshapenResourceAccess")
    void aMisshapenResourceAccess_addsNothingToTheUserRole(Object resourceAccess) {
        assertThat(authorityNames(converter.convert(jwtWithResourceAccess(resourceAccess))))
                .containsExactly(USER_ROLE);
    }

    private static Stream<Object> misshapenResourceAccess() {
        return Stream.of(
                "staff",
                List.of("staff"),
                Map.of(),
                Collections.singletonMap(CLIENT_ID, null),
                Map.of(CLIENT_ID, "staff"),
                Map.of(CLIENT_ID, List.of("staff")),
                Map.of(CLIENT_ID, Map.of()),
                Map.of(CLIENT_ID, Collections.singletonMap("roles", null)),
                Map.of(CLIENT_ID, Map.of("roles", "staff")),
                Map.of(CLIENT_ID, Map.of("roles", Map.of("staff", true))),
                Map.of(CLIENT_ID, Map.of("roles", Collections.singletonList(null))),
                Map.of(CLIENT_ID, Map.of("roles", List.of(List.of("staff")))));
    }

    private Jwt jwtWithResourceAccess(Object resourceAccess) {
        return jwt("alice@example.com", false, resourceAccess);
    }

    @Test
    void emailVerifiedAuthority_isNotACerbosRole() {
        AbstractAuthenticationToken token = converter.convert(jwt("alice@example.com", true));
        PlaygroundPrincipal principal = (PlaygroundPrincipal) token.getPrincipal();

        PermissionPrincipal permissionPrincipal = SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal);

        assertThat(permissionPrincipal.getRoles()).containsExactlyInAnyOrder("user");
    }
}
