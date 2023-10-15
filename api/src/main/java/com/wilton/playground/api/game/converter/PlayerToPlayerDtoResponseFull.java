package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.PlayerDto;
import com.wilton.playground.game.domain.Player;
import org.springframework.core.convert.converter.Converter;

public class PlayerToPlayerDtoResponseFull implements Converter<Player, PlayerDto.Response.Full> {
    @Override
    public PlayerDto.Response.Full convert(Player source) {
        return new PlayerDto.Response.Full(
                source.getId(),
                source.getFirstName(),
                source.getLastName(),
                source.getAge(),
                source.getHeight(),
                source.getWeight()
        );
    }
}
