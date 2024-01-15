package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.SavePlayerResponse;
import com.wilton.playground.domain.game.Player;
import org.springframework.core.convert.converter.Converter;

public class PlayerToSavePlayerResponse implements Converter<Player, SavePlayerResponse> {
    @Override
    public SavePlayerResponse convert(Player source) {
        return new SavePlayerResponse(
                source.getId(),
                source.getFirstName(),
                source.getLastName(),
                source.getAge(),
                source.getHeight(),
                source.getWeight()
        );
    }
}
