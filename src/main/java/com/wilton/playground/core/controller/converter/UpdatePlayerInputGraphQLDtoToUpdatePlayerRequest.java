package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.UpdatePlayerInputGraphQLDto;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdatePlayerInputGraphQLDtoToUpdatePlayerRequest
        implements Converter<UpdatePlayerInputGraphQLDto, UpdatePlayerRequest> {
    @Override
    public @Nullable UpdatePlayerRequest convert(UpdatePlayerInputGraphQLDto source) {
        UpdatePlayerRequest destination = new UpdatePlayerRequest();
        destination.setId(source.id());
        destination.setAge(source.age());
        destination.setHeight(source.height());
        destination.setWeight(source.weight());
        return destination;
    }
}
