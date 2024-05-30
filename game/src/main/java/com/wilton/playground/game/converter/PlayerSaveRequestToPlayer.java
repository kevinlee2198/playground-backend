package com.wilton.playground.game.converter;

import com.wilton.playground.domain.game.Player;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.springframework.core.convert.converter.Converter;

public class PlayerSaveRequestToPlayer implements Converter<PlayerSaveRequest, Player> {
    @Override
    public Player convert(PlayerSaveRequest source) {
        Player player = new Player();
        player.setId(source.getId());
        player.setFirstName(source.getFirstName());
        player.setLastName(source.getLastName());
        player.setAge(source.getAge());
        player.setHeight(source.getHeight());
        player.setWeight(source.getWeight());
        player.setBiography(source.getBiography());
        return player;
    }
}
