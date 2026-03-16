package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Player;
import org.springframework.core.convert.converter.Converter;

public class PlayerToPlayerGraphQLDto implements Converter<Player, PlayerGraphQLDto> {
    @Override
    public PlayerGraphQLDto convert(Player source) {
        return new PlayerGraphQLDto(
                source.getId(),
                source.getAge(),
                source.getHeight(),
                source.getWeight(),
                source.getPlaygroundUser().getId());
    }
}
