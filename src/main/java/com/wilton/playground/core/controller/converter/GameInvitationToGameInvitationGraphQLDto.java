package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.GameInvitationGraphQLDto;
import com.wilton.playground.core.domain.GameInvitation;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class GameInvitationToGameInvitationGraphQLDto implements Converter<GameInvitation, GameInvitationGraphQLDto> {
    @Override
    public @Nullable GameInvitationGraphQLDto convert(GameInvitation source) {
        return new GameInvitationGraphQLDto(
                source.getId(),
                source.getGame().getId(),
                source.getInviter().getId(),
                source.getInvitee().getId(),
                source.getStatus(),
                source.getAcceptedDate(),
                source.getCreatedDate());
    }
}
