package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.PlayerGraphQLDto;
import com.wilton.playground.domain.game.Player;
import org.springframework.core.convert.converter.Converter;

public class PlayerToPlayerGraphQLDto implements Converter<Player, PlayerGraphQLDto> {
    @Override
    public PlayerGraphQLDto convert(Player source) {
        PlayerGraphQLDto destination = new PlayerGraphQLDto();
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
