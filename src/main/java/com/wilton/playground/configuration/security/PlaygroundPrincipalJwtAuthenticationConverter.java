package com.wilton.playground.configuration.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.configuration.properties.PlaygroundSecurityProperties;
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
    private final String clientId;

    public static final String USER_AUTHORITY = "USER";

    @Autowired
    public PlaygroundPrincipalJwtAuthenticationConverter(
            PlaygroundUserService playgroundUserService, PlaygroundSecurityProperties securityProperties) {
        this.playgroundUserService = playgroundUserService;
        this.clientId = securityProperties.clientId();
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt source) {
        PlaygroundUser playgroundUser = playgroundUserService
                .getByKeycloakSub(source.getSubject())
                .map(user -> playgroundUserService.syncWithToken(user, source))
                .orElseGet(() -> playgroundUserService.createUserIfMissing(source));

        Set<GrantedAuthority> authorities = SecurityUtil.getPrincipalRoles(source, clientId).stream()
                .map(role -> new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + role.toUpperCase()))
                .collect(Collectors.toSet());

        authorities.add(new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + USER_AUTHORITY));

        // email_verified attests the JWT's email, not the stored one on the principal. If storing the JWT's email
        // failed, the stored one may still be an unverified address from provisioning. Requiring both to match
        // stops that user from claiming invitations addressed to it.
        String jwtEmail = SecurityUtil.getPrincipalEmail(source);
        if (SecurityUtil.isEmailVerified(source)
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

        return new JwtAuthenticationToken(
                source, authorities, playgroundUser.getId().toString()) {
            @Override
            public Object getPrincipal() {
                return principal;
            }
        };
    }
}
