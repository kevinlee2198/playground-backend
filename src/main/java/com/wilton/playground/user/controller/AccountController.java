package com.wilton.playground.user.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SignedInWithoutAccount;
import com.wilton.playground.user.controller.dto.MyAccountGraphQLDto;
import com.wilton.playground.user.controller.dto.OpenAccountInputGraphQLDto;
import com.wilton.playground.user.controller.dto.OpenAccountResponseGraphQLDto;
import com.wilton.playground.user.service.AccountState;
import com.wilton.playground.user.service.PlaygroundUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AccountController {

    private static final String SIGNED_IN_WITH_OR_WITHOUT_ACCOUNT = "isAuthenticated() or authentication instanceof"
            + " T(com.wilton.playground.common.security.SignedInWithoutAccount)";

    private final PlaygroundUserService playgroundUserService;

    @Autowired
    AccountController(PlaygroundUserService playgroundUserService) {
        this.playgroundUserService = playgroundUserService;
    }

    @QueryMapping
    public MyAccountGraphQLDto myAccount(
            Authentication authentication, @ContextValue(required = false) PlaygroundPrincipal principal) {
        if (authentication instanceof SignedInWithoutAccount person) {
            return new MyAccountGraphQLDto(playgroundUserService.stateWithoutAccount(person.getToken()));
        }
        return principal == null ? null : new MyAccountGraphQLDto(AccountState.ACTIVE);
    }

    @PreAuthorize(SIGNED_IN_WITH_OR_WITHOUT_ACCOUNT)
    @MutationMapping
    public Object openAccount(@Argument OpenAccountInputGraphQLDto input, Authentication authentication) {
        AccountState state = authentication instanceof SignedInWithoutAccount person
                ? playgroundUserService.openAccount(person.getToken(), input.birthDate())
                : AccountState.ACTIVE;
        return new OpenAccountResponseGraphQLDto(new MyAccountGraphQLDto(state));
    }
}
