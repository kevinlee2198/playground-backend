package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.UpdateGroupPlaceholderPlayerInputGraphQLDto;
import com.wilton.playground.league.casual.service.dto.UpdateGroupPlaceholderPlayerRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateGroupPlaceholderPlayerInputGraphQLDtoToUpdateRequest
        implements Converter<UpdateGroupPlaceholderPlayerInputGraphQLDto, UpdateGroupPlaceholderPlayerRequest> {

    @Override
    public @Nullable UpdateGroupPlaceholderPlayerRequest convert(UpdateGroupPlaceholderPlayerInputGraphQLDto source) {
        return new UpdateGroupPlaceholderPlayerRequest(source.playerId(), source.displayName());
    }
}
