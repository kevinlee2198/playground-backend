package com.wilton.playground.user.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.RotateIcalTokenResponseGraphQLDto;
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

    @Autowired
    public UserIcalTokenController(UserIcalTokenService userIcalTokenService) {
        this.userIcalTokenService = userIcalTokenService;
    }

    @PreAuthorize("isAuthenticated()")
    @SchemaMapping(typeName = "CurrentUser", field = "icalToken")
    public String icalToken(CurrentUserGraphQLDto currentUser, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return userIcalTokenService.getOrCreateIcalToken(principal.id());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public RotateIcalTokenResponseGraphQLDto rotateIcalToken(@AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new RotateIcalTokenResponseGraphQLDto(userIcalTokenService.rotateIcalToken(principal.id()));
    }
}
