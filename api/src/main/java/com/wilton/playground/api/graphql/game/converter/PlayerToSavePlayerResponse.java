package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.SavePlayerResponse;
import com.wilton.playground.domain.game.Player;
import org.springframework.core.convert.converter.Converter;

public class PlayerToSavePlayerResponse implements Converter<Player, SavePlayerResponse> {
    @Override
    public SavePlayerResponse convert(Player source) {
        SavePlayerResponse destination = new SavePlayerResponse();
        destination.setId(source.getId());
        destination.setFirstName(source.getFirstName());
        destination.setLastName(source.getLastName());
        destination.setAge(source.getAge());
        destination.setHeight(source.getHeight());
        destination.setWeight(source.getWeight());
        destination.setBiography(source.getBiography());
        return destination;
    }
}
