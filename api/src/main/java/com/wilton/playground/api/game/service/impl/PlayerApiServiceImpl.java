package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.PlayerDto;
import com.wilton.playground.api.game.service.PlayerApiService;
import com.wilton.playground.common.exception.PlaygroundConversionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.game.service.PlayerService;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.stereotype.Service;

@Service
public class PlayerApiServiceImpl implements PlayerApiService {
    private final PlayerService playerService;
    private final ConversionService conversionService;

    @Autowired
    public PlayerApiServiceImpl(PlayerService playerService, ConversionService conversionService) {
        this.playerService = playerService;
        this.conversionService = conversionService;
    }

    @Override
    public PlayerDto.Response.Full getPlayer(Long id) {
        return playerService.getPlayer(id)
                .map(player -> conversionService.convert(player, PlayerDto.Response.Full.class))
                .orElseThrow(() -> new ResourceNotFoundException("player", "id", id));
    }

    @Override
    public PlayerDto.Response.Full getPlayer(String email) {
        return playerService.getPlayer(email)
                .map(player -> conversionService.convert(player, PlayerDto.Response.Full.class))
                .orElseThrow(() -> new ResourceNotFoundException("player", "created_by", email));    }

    @Override
    public PlayerDto.Response.Full createNewPlayer(PlayerDto.Request.Save savePlayerRequest) {
        return savePlayer(null, savePlayerRequest);
    }

    @Override
    public PlayerDto.Response.Full savePlayer(Long id, PlayerDto.Request.Save savePlayerRequest) {
        PlayerSaveRequest requestInternal = conversionService.convert(savePlayerRequest, PlayerSaveRequest.class);
        if (requestInternal == null) {
            throw new PlaygroundConversionException("Unable to convert savePlayerRequest to PlayerSaveRequest");
        }
        requestInternal.setId(id);
        return conversionService.convert(playerService.savePlayer(requestInternal), PlayerDto.Response.Full.class);
    }

    @Override
    public void deletePlayer(Long id) {
        playerService.deletePlayer(id);
    }
}
