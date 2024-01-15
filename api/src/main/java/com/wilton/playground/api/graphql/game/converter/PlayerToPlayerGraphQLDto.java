package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.PlayerGraphQLDto;
import com.wilton.playground.domain.game.Player;
import org.springframework.core.convert.converter.Converter;

public class PlayerToPlayerGraphQLDto implements Converter<Player, PlayerGraphQLDto> {
    @Override
    public PlayerGraphQLDto convert(Player source) {
        return new PlayerGraphQLDto(
                source.getId(),
                source.getFirstName(),
                source.getLastName(),
                source.getAge(),
                source.getHeight(),
                source.getWeight()
        );
    }
}
