package com.wilton.playground.configuration.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

@Component
public class PlaygroundPrincipalJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {
    private final PlaygroundUserService playgroundUserService;

    public static final String USER_AUTHORITY = "USER";

    @Autowired
    public PlaygroundPrincipalJwtAuthenticationConverter(PlaygroundUserService playgroundUserService) {
        this.playgroundUserService = playgroundUserService;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt source) {
        PlaygroundUser playgroundUser = playgroundUserService
                .getByKeycloakSub(source.getSubject())
                .orElseGet(() ->
                        // Not found → First login → Provision user
                        playgroundUserService.createUser(source));

        Set<GrantedAuthority> authorities = SecurityUtil.getPrincipalRoles(source).stream()
                .map(role -> new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + role.toUpperCase()))
                .collect(Collectors.toSet());

        authorities.add(new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + USER_AUTHORITY));

        // email_verified attests the CURRENT JWT email, while the principal's email is the stored one set at
        // provisioning. Requiring both to match stops a user provisioned with an unverified address from
        // verifying a different one and claiming invitations addressed to the first.
        String jwtEmail = source.getClaimAsString("email");
        if (Boolean.TRUE.equals(source.getClaimAsBoolean("email_verified"))
                && jwtEmail != null
                && jwtEmail.equalsIgnoreCase(playgroundUser.getEmail())) {
            authorities.add(new SimpleGrantedAuthority(SecurityConstants.EMAIL_VERIFIED_AUTHORITY));
        }

        PlaygroundPrincipal principal = new PlaygroundPrincipal(
                playgroundUser.getId(),
                playgroundUser.getUsername(),
                playgroundUser.getEmail(),
                playgroundUser.getFirstName(),
                playgroundUser.getLastName(),
                playgroundUser.getDisplayName(),
                authorities,
                playgroundUser.getLocale(),
                new ConcurrentHashMap<>());

        // Create Authentication with the User as the principal
        return new JwtAuthenticationToken(
                source, authorities, playgroundUser.getId().toString()) {
            @Override
            public Object getPrincipal() {
                return principal;
            }
        };
    }
}
