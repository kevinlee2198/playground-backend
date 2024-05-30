package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.SavePlayerInput;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.springframework.core.convert.converter.Converter;

public class SavePlayerInputToPlayerSaveRequest implements Converter<SavePlayerInput, PlayerSaveRequest> {
    @Override
    public PlayerSaveRequest convert(SavePlayerInput source) {
        PlayerSaveRequest destination = new PlayerSaveRequest();
        destination.setId(source.id());
        destination.setFirstName(source.firstName());
        destination.setLastName(source.lastName());
        destination.setAge(source.age());
        destination.setHeight(source.height());
        destination.setWeight(source.weight());
        destination.setBiography(source.biography());
        return destination;
    }
}
