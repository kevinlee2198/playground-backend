package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.SavePlayerInputGraphQLDto;
import com.wilton.playground.core.service.dto.PlayerSaveRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class SavePlayerInputGraphQLDtoToPlayerSaveRequest
        implements Converter<SavePlayerInputGraphQLDto, PlayerSaveRequest> {
    @Override
    public @Nullable PlayerSaveRequest convert(SavePlayerInputGraphQLDto source) {
        PlayerSaveRequest playerSaveRequest = new PlayerSaveRequest();
        playerSaveRequest.setId(source.id());
        playerSaveRequest.setFirstName(source.firstName());
        playerSaveRequest.setLastName(source.lastName());
        playerSaveRequest.setAge(source.age());
        playerSaveRequest.setHeight(source.height());
        playerSaveRequest.setWeight(source.weight());
        playerSaveRequest.setBiography(source.biography());
        return playerSaveRequest;
    }
}
