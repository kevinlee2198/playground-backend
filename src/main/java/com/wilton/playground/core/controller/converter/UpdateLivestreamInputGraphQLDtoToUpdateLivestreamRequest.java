package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.UpdateLivestreamInputGraphQLDto;
import com.wilton.playground.core.service.dto.UpdateLivestreamRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateLivestreamInputGraphQLDtoToUpdateLivestreamRequest
        implements Converter<UpdateLivestreamInputGraphQLDto, UpdateLivestreamRequest> {
    @Override
    public @Nullable UpdateLivestreamRequest convert(UpdateLivestreamInputGraphQLDto source) {
        UpdateLivestreamRequest destination = new UpdateLivestreamRequest();
        destination.setId(source.id());
        destination.setTitle(source.title());
        destination.setDescription(source.description());
        return destination;
    }
}
