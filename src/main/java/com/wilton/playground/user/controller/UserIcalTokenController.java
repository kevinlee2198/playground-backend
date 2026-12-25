package com.wilton.playground.user.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.RotateIcalTokenResponseGraphQLDto;
import com.wilton.playground.user.service.IcalTokenRateLimiter;
import com.wilton.playground.user.service.UserIcalTokenService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class UserIcalTokenController {

    private final UserIcalTokenService userIcalTokenService;

    private final IcalTokenRateLimiter icalTokenRateLimiter;

    @Autowired
    UserIcalTokenController(UserIcalTokenService userIcalTokenService, IcalTokenRateLimiter icalTokenRateLimiter) {
        this.userIcalTokenService = userIcalTokenService;
        this.icalTokenRateLimiter = icalTokenRateLimiter;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object rotateIcalToken(@AuthenticationPrincipal PlaygroundPrincipal principal) {
        icalTokenRateLimiter.tryConsumeOrThrow(principal.id());
        return new RotateIcalTokenResponseGraphQLDto(userIcalTokenService.rotateIcalToken(principal.id()));
    }
}
