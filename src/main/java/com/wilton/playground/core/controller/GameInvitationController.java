package com.wilton.playground.core.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.SendGameInvitationsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.SendGameInvitationsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.WithdrawGameInvitationsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.WithdrawGameInvitationsResponseGraphQLDto;
import com.wilton.playground.core.service.GameInvitationService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameInvitationController {

    private final GameInvitationService gameInvitationService;

    @Autowired
    GameInvitationController(GameInvitationService gameInvitationService) {
        this.gameInvitationService = gameInvitationService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object sendGameInvitations(
            @Argument @Valid SendGameInvitationsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        List<Long> notInvited = gameInvitationService.sendInvitations(input.gameId(), input.userIds(), principal);
        return new SendGameInvitationsResponseGraphQLDto(notInvited);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object withdrawGameInvitations(
            @Argument @Valid WithdrawGameInvitationsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        gameInvitationService.withdrawInvitations(input.gameId(), input.athleteIds(), principal);
        return new WithdrawGameInvitationsResponseGraphQLDto(input.gameId());
    }
}
