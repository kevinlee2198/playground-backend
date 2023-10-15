package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.PlayerDto;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.springframework.core.convert.converter.Converter;

public class PlayerDtoRequestSaveToPlayerSaveRequest implements Converter<PlayerDto.Request.Save, PlayerSaveRequest> {
    @Override
    public PlayerSaveRequest convert(PlayerDto.Request.Save source) {
        final PlayerSaveRequest destination = new PlayerSaveRequest();
        destination.setFirstName(source.firstName());
        destination.setLastName(source.lastName());
        destination.setAge(source.age());
        destination.setHeight(source.height());
        destination.setWeight(source.weight());
        return destination;
    }
}
