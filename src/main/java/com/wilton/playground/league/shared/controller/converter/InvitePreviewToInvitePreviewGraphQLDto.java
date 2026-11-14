package com.wilton.playground.league.shared.controller.converter;

import com.wilton.playground.league.shared.controller.dto.InvitePreviewGraphQLDto;
import com.wilton.playground.league.shared.service.dto.InvitePreview;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class InvitePreviewToInvitePreviewGraphQLDto implements Converter<InvitePreview, InvitePreviewGraphQLDto> {

    @Override
    public @Nullable InvitePreviewGraphQLDto convert(InvitePreview source) {
        return new InvitePreviewGraphQLDto(
                source.ownerName(),
                source.ownerType(),
                source.sport(),
                source.memberCount(),
                source.invitedByUserId(),
                source.displayAdminUserIds(),
                source.kind(),
                source.status(),
                source.expiresAt(),
                source.usesRemaining(),
                source.ownerArchived());
    }
}
