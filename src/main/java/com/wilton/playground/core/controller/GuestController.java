package com.wilton.playground.core.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GuestParticipantGraphQLDto;
import com.wilton.playground.core.service.GuestService;
import graphql.relay.Edge;
import graphql.schema.DataFetchingEnvironment;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.pagination.CursorStrategy;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GuestController {
    private static final int DEFAULT_FIRST = 10;
    private static final int MAX_FIRST = 50;
    private static final int MAX_SEARCH_LENGTH = 100;

    private final GuestService guestService;
    private final ConversionService conversionService;
    private final CursorStrategy<ScrollPosition> cursorStrategy;

    @Autowired
    GuestController(
            GuestService guestService,
            ConversionService conversionService,
            CursorStrategy<ScrollPosition> cursorStrategy) {
        this.guestService = guestService;
        this.conversionService = conversionService;
        this.cursorStrategy = cursorStrategy;
    }

    @PreAuthorize("isAuthenticated()")
    @SchemaMapping(typeName = "CurrentUser", field = "guests")
    public Window<GuestParticipantGraphQLDto> guests(
            @Argument String search,
            @Argument Integer first,
            @Argument String after,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        int limit = Objects.requireNonNullElse(first, DEFAULT_FIRST);
        if (limit < 1 || limit > MAX_FIRST) {
            throw new IllegalArgumentException("first must be between 1 and 50.");
        }
        if (search != null && search.strip().codePoints().count() > MAX_SEARCH_LENGTH) {
            throw new IllegalArgumentException("search must be at most 100 characters.");
        }
        if (search != null && search.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("search must not contain a NUL character.");
        }
        ScrollPosition position = after == null ? ScrollPosition.keyset() : decode(after);
        return guestService
                .getOwnedGuests(search, position, limit, principal)
                .map(guest -> conversionService.convert(guest, GuestParticipantGraphQLDto.class));
    }

    private ScrollPosition decode(String cursor) {
        try {
            return cursorStrategy.fromCursor(cursor);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid cursor.");
        }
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
