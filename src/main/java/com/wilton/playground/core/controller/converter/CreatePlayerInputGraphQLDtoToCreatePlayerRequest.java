package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.CreatePlayerInputGraphQLDto;
import com.wilton.playground.core.service.dto.CreatePlayerRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreatePlayerInputGraphQLDtoToCreatePlayerRequest
        implements Converter<CreatePlayerInputGraphQLDto, CreatePlayerRequest> {
    @Override
    public @Nullable CreatePlayerRequest convert(CreatePlayerInputGraphQLDto source) {
        CreatePlayerRequest destination = new CreatePlayerRequest();
        destination.setAge(source.age());
        destination.setHeight(source.height());
        destination.setWeight(source.weight());
        return destination;
    }
}
