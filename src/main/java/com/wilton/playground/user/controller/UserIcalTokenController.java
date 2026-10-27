package com.wilton.playground.user.controller;

import com.wilton.playground.common.controller.dto.error.RateLimitedError;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.RotateIcalTokenResponseGraphQLDto;
import com.wilton.playground.user.exception.IcalTokenRateLimitException;
import com.wilton.playground.user.service.IcalTokenRateLimiter;
import com.wilton.playground.user.service.UserIcalTokenService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserIcalTokenController {

    private final UserIcalTokenService userIcalTokenService;

    private final IcalTokenRateLimiter icalTokenRateLimiter;

    @Autowired
    public UserIcalTokenController(
            UserIcalTokenService userIcalTokenService, IcalTokenRateLimiter icalTokenRateLimiter) {
        this.userIcalTokenService = userIcalTokenService;
        this.icalTokenRateLimiter = icalTokenRateLimiter;
    }

    @PreAuthorize("isAuthenticated()")
    @SchemaMapping(typeName = "CurrentUser", field = "icalToken")
    public String icalToken(CurrentUserGraphQLDto currentUser, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return userIcalTokenService.getOrCreateIcalToken(principal.id());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object rotateIcalToken(@AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            icalTokenRateLimiter.tryConsumeOrThrow(principal.id());
        } catch (IcalTokenRateLimitException e) {
            int retryAfterSeconds = (int) Math.max(1, Math.ceil(e.getRetryAfterNanos() / 1_000_000_000.0));
            return new RateLimitedError(e.getMessage(), retryAfterSeconds);
        }
        return new RotateIcalTokenResponseGraphQLDto(userIcalTokenService.rotateIcalToken(principal.id()));
    }
}
