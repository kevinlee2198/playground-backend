package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Player;
import org.springframework.core.convert.converter.Converter;
import org.springframework.modulith.NamedInterface;

@NamedInterface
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
