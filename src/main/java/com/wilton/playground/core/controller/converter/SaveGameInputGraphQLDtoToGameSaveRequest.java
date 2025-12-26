package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.SaveGameInputGraphQLDto;
import com.wilton.playground.core.service.dto.GameSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SaveGameInputGraphQLDtoToGameSaveRequest implements Converter<SaveGameInputGraphQLDto, GameSaveRequest> {
    @Override
    public @Nullable GameSaveRequest convert(SaveGameInputGraphQLDto source) {
        GameSaveRequest destination = new GameSaveRequest();
        destination.setId(source.id());
        destination.setSportType(source.sportType());
        destination.setStartDate(source.startDate());
        return destination;
    }
}
