package com.wilton.playground.league.shared.controller.converter;

import com.wilton.playground.league.shared.controller.dto.InviteLinkGraphQLDto;
import com.wilton.playground.league.shared.domain.InviteLink;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class InviteLinkToInviteLinkGraphQLDto implements Converter<InviteLink, InviteLinkGraphQLDto> {

    @Override
    public @Nullable InviteLinkGraphQLDto convert(InviteLink source) {
        return new InviteLinkGraphQLDto(
                source.getId(),
                source.getOwnerType(),
                source.getOwnerId(),
                source.getCreatedById(),
                tokenPreview(source.getToken()),
                source.getRole(),
                source.getMaxUses(),
                source.getUsesRemaining(),
                source.getExpiresAt(),
                source.getRevokedAt(),
                source.getRevokedById(),
                source.getCreatedDate());
    }

    private static String tokenPreview(String token) {
        if (token == null) {
            return "";
        }
        int n = token.length();
        return "…" + token.substring(Math.max(0, n - 6));
    }
}
