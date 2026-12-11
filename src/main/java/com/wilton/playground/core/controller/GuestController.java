package com.wilton.playground.core.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GuestParticipantGraphQLDto;
import com.wilton.playground.core.service.GuestService;
import graphql.relay.Edge;
import graphql.schema.DataFetchingEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GuestController {
    private static final int DEFAULT_FIRST = 10;
    private static final int MAX_FIRST = 50;
    private static final int MAX_SEARCH_LENGTH = 100;

    private final GuestService guestService;
    private final ConversionService conversionService;

    @Autowired
    public GuestController(GuestService guestService, ConversionService conversionService) {
        this.guestService = guestService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @SchemaMapping(typeName = "CurrentUser", field = "guests")
    public Window<GuestParticipantGraphQLDto> guests(
            @Argument String search,
            @Argument Integer first,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        int limit = first == null ? DEFAULT_FIRST : first;
        if (limit < 1 || limit > MAX_FIRST) {
            throw new IllegalArgumentException("first must be between 1 and 50.");
        }
        if (search != null && search.codePointCount(0, search.length()) > MAX_SEARCH_LENGTH) {
            throw new IllegalArgumentException("search must be at most 100 characters.");
        }
        if (search != null && search.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("search must not contain a NUL character.");
        }
        ScrollPosition position = subrange.position().orElse(ScrollPosition.keyset());
        return guestService
                .getOwnedGuests(search, position, limit, principal)
                .map(guest -> conversionService.convert(guest, GuestParticipantGraphQLDto.class));
    }

    @SchemaMapping(typeName = "OwnedGuestEdge", field = "gameCount")
    public Integer edgeGameCount(DataFetchingEnvironment env) {
        Object source = env.getSource();
        if (source instanceof Edge<?> edge && edge.getNode() instanceof GuestParticipantGraphQLDto dto) {
            return dto.gameCount();
        }
        return null;
    }
}
